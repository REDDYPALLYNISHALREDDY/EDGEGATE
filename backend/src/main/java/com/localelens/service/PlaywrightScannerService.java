package com.localelens.service;

import com.localelens.model.document.DomSnapshot;
import com.localelens.model.document.DomSnapshot.DomElement;
import com.localelens.model.document.ReproductionTrace;
import com.localelens.model.document.ScreenshotEvidence;
import com.localelens.model.entity.GlossaryTerm;
import com.localelens.model.entity.IssueSeverity;
import com.localelens.model.entity.PageTarget;
import com.localelens.model.entity.RunStatus;
import com.localelens.model.entity.TestIssue;
import com.localelens.model.entity.TestRun;
import com.localelens.repository.jpa.GlossaryTermRepository;
import com.localelens.repository.jpa.PageTargetRepository;
import com.localelens.repository.jpa.TestIssueRepository;
import com.localelens.repository.jpa.TestRunRepository;
import com.localelens.repository.mongo.DomSnapshotRepository;
import com.localelens.repository.mongo.ReproductionTraceRepository;
import com.localelens.repository.mongo.ScreenshotEvidenceRepository;
import com.localelens.service.LanguageAnalysisService.TextFinding;
import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.options.LoadState;
import com.microsoft.playwright.options.WaitForSelectorState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@Service
public class PlaywrightScannerService {

    private static final Logger log = LoggerFactory.getLogger(PlaywrightScannerService.class);

    private record ScanTarget(String url, String viewportLabel, int width, int height) {
    }

    private record IssueCandidate(
            String type,
            String selector,
            String text,
            String details,
            int x,
            int y,
            int w,
            int h
    ) {
    }

    private static final Map<String, String> LOCALE_TAGS = Map.of(
            "en", "en-IN",
            "te", "te-IN",
            "hi", "hi-IN",
            "ta", "ta-IN"
    );

    private static final String EXTRACT_TEXT_NODES_JS = """
            () => {
              const skipTags = new Set(["SCRIPT", "STYLE", "NOSCRIPT", "OPTION", "TEXTAREA", "SVG", "CODE", "PRE"]);
              const nodes = [];
              const texts = [];
              const walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT);
              let current;
              while ((current = walker.nextNode())) {
                const parent = current.parentElement;
                if (!parent || skipTags.has(parent.tagName)) continue;
                const style = window.getComputedStyle(parent);
                if (style.display === "none" || style.visibility === "hidden" || parseFloat(style.opacity) === 0) {
                  continue;
                }
                const val = current.nodeValue;
                if (!val || !val.trim()) continue;
                nodes.push(current);
                texts.push(val);
              }
              window.__localelensTextNodes = nodes;
              return texts;
            }
            """;

    private static final String APPLY_TEXT_NODES_JS = """
            (replacements) => {
              const nodes = window.__localelensTextNodes || [];
              const count = Math.min(nodes.length, replacements.length);
              for (let i = 0; i < count; i++) {
                nodes[i].nodeValue = replacements[i];
              }
              delete window.__localelensTextNodes;
              return count;
            }
            """;

    private static final String EXTRACT_AUDIT_ELEMENTS_JS = """
            () => {
              const skipTags = new Set(["SCRIPT", "STYLE", "NOSCRIPT", "SELECT", "OPTION", "SVG", "CODE", "PRE"]);
              function getSelector(el) {
                if (!el) return "unknown";
                if (el.id) return "#" + el.id;
                let sel = el.tagName.toLowerCase();
                if (typeof el.className === "string" && el.className.trim()) {
                  const cls = el.className.trim().split(/\\s+/).slice(0, 2).join(".");
                  if (cls) sel += "." + cls;
                }
                return sel;
              }
              function getStableKey(el) {
                if (el.id) return "#" + el.id;
                const parts = [];
                let cur = el;
                while (cur && cur.nodeType === 1 && cur.tagName !== "BODY") {
                  let idx = 1;
                  let sib = cur.previousElementSibling;
                  while (sib) {
                    if (sib.tagName === cur.tagName) idx++;
                    sib = sib.previousElementSibling;
                  }
                  parts.unshift(cur.tagName.toLowerCase() + ":nth-of-type(" + idx + ")");
                  cur = cur.parentElement;
                }
                return parts.join(">");
              }

              const out = [];
              const seen = new Set();
              const candidates = document.querySelectorAll("h1,h2,h3,h4,h5,h6,p,button,a,label,span,td,th,li,div");
              candidates.forEach((el) => {
                if (skipTags.has(el.tagName)) return;
                const style = window.getComputedStyle(el);
                if (style.display === "none" || style.visibility === "hidden" || parseFloat(style.opacity) === 0) {
                  return;
                }
                const rect = el.getBoundingClientRect();
                if (rect.width <= 0 || rect.height <= 0) return;

                let hasDirectText = false;
                for (const child of el.childNodes) {
                  if (child.nodeType === 3 && child.nodeValue && child.nodeValue.trim().length > 0) {
                    hasDirectText = true;
                    break;
                  }
                }
                if (el.children.length > 0 && !hasDirectText) return;

                const text = (el.innerText || "").trim().replace(/\\s+/g, " ");
                if (!text) return;

                const stableKey = getStableKey(el);
                if (seen.has(stableKey)) return;
                seen.add(stableKey);

                out.push({
                  stableKey,
                  selector: getSelector(el),
                  text: text.slice(0, 400),
                  x: Math.round(rect.left + window.scrollX),
                  y: Math.round(rect.top + window.scrollY),
                  w: Math.round(rect.width),
                  h: Math.round(rect.height)
                });
              });
              return out;
            }
            """;

    private static final String SNAPSHOT_JS = """
            () => {
              function getSelector(el) {
                if (!el) return "unknown";
                if (el.id) return "#" + el.id;
                let sel = el.tagName.toLowerCase();
                if (typeof el.className === "string" && el.className.trim()) {
                  const cls = el.className.trim().split(/\\s+/).slice(0, 2).join(".");
                  if (cls) sel += "." + cls;
                }
                return sel;
              }

              const result = [];
              const nodes = document.querySelectorAll("h1,h2,h3,h4,h5,h6,p,button,a,label,span,input,select,textarea,td,th,li");
              nodes.forEach((el) => {
                const style = window.getComputedStyle(el);
                if (style.display === "none" || style.visibility === "hidden" || parseFloat(style.opacity) === 0) {
                  return;
                }
                const r = el.getBoundingClientRect();
                if (r.width <= 0 || r.height <= 0) return;

                result.push({
                  selector: getSelector(el),
                  tagName: el.tagName.toLowerCase(),
                  text: (el.innerText || el.value || "").trim().replace(/\\s+/g, " ").slice(0, 120),
                  x: Math.round((r.left + window.scrollX) * 100) / 100,
                  y: Math.round((r.top + window.scrollY) * 100) / 100,
                  width: Math.round(r.width * 100) / 100,
                  height: Math.round(r.height * 100) / 100,
                  scrollWidth: el.scrollWidth,
                  clientWidth: el.clientWidth,
                  scrollHeight: el.scrollHeight,
                  clientHeight: el.clientHeight,
                  overflowX: style.overflowX,
                  overflowY: style.overflowY
                });
              });
              return result;
            }
            """;

    private static final String DETECT_JS = """
            () => {
              const issues = [];
              const seen = new Set();

              function getSelector(el) {
                if (!el) return "unknown";
                if (el.id) return "#" + el.id;
                let sel = el.tagName.toLowerCase();
                if (typeof el.className === "string" && el.className.trim()) {
                  const cls = el.className.trim().split(/\\s+/).slice(0, 2).join(".");
                  if (cls) sel += "." + cls;
                }
                return sel;
              }

              function isVisible(el) {
                const style = window.getComputedStyle(el);
                if (style.display === "none" || style.visibility === "hidden" || parseFloat(style.opacity) === 0) {
                  return false;
                }
                const r = el.getBoundingClientRect();
                return r.width > 0 && r.height > 0;
              }

              function addIssue(type, el, details, rect) {
                const selector = getSelector(el);
                const key = type + "|" + selector;
                if (seen.has(key)) return;
                seen.add(key);
                issues.push({
                  type,
                  selector,
                  text: type === "HORIZONTAL_OVERFLOW" ? "" : ((el && el.innerText) || "").trim().replace(/\\s+/g, " ").slice(0, 120),
                  details,
                  x: Math.round(rect.left + window.scrollX),
                  y: Math.round(rect.top + window.scrollY),
                  w: Math.round(rect.width),
                  h: Math.round(rect.height)
                });
              }

              if (document.documentElement.scrollWidth > window.innerWidth + 1) {
                addIssue(
                  "HORIZONTAL_OVERFLOW",
                  document.documentElement,
                  "scrollWidth=" + document.documentElement.scrollWidth + " > innerWidth=" + window.innerWidth,
                  { left: 0, top: 0, width: window.innerWidth, height: Math.min(document.documentElement.scrollHeight, 600) }
                );
              }

              const textTags = "h1,h2,h3,h4,h5,h6,p,button,a,label,span,td,th,li,div";
              const headingOrControl = new Set(["BUTTON", "A", "LABEL", "H1", "H2", "H3", "H4", "H5", "H6"]);
              document.querySelectorAll(textTags).forEach((el) => {
                if (!isVisible(el)) return;
                const text = (el.innerText || "").trim();
                if (!text) return;
                if (el.children.length > 0 && !headingOrControl.has(el.tagName)) return;

                const style = window.getComputedStyle(el);
                const clipsX = style.overflowX === "hidden" || style.overflowX === "clip" || style.textOverflow === "ellipsis";
                const clipsY = style.overflowY === "hidden" || style.overflowY === "clip";
                const rect = el.getBoundingClientRect();

                if (clipsX && el.scrollWidth > el.clientWidth + 1) {
                  addIssue(
                    "TRUNCATION",
                    el,
                    "horizontal clip: scrollWidth=" + el.scrollWidth + " > clientWidth=" + el.clientWidth,
                    rect
                  );
                } else if (clipsY && el.scrollHeight > el.clientHeight + 1) {
                  addIssue(
                    "TRUNCATION",
                    el,
                    "vertical clip: scrollHeight=" + el.scrollHeight + " > clientHeight=" + el.clientHeight,
                    rect
                  );
                }
              });

              const parents = new Set();
              document.querySelectorAll("button,a,label,span,h1,h2,h3,h4,p,input,select,textarea").forEach((el) => {
                if (el.parentElement) parents.add(el.parentElement);
              });
              const formTags = new Set(["INPUT", "SELECT", "TEXTAREA"]);
              parents.forEach((parent) => {
                const kids = Array.from(parent.children).filter((c) => {
                  if (!isVisible(c)) return false;
                  return ((c.innerText || "").trim().length > 0) || formTags.has(c.tagName);
                });
                for (let i = 0; i < kids.length; i++) {
                  const a = kids[i];
                  const ra = a.getBoundingClientRect();
                  for (let j = i + 1; j < kids.length; j++) {
                    const b = kids[j];
                    const rb = b.getBoundingClientRect();
                    const ix = Math.min(ra.right, rb.right) - Math.max(ra.left, rb.left);
                    const iy = Math.min(ra.bottom, rb.bottom) - Math.max(ra.top, rb.top);
                    if (ix > 2 && iy > 2) {
                      const union = {
                        left: Math.min(ra.left, rb.left),
                        top: Math.min(ra.top, rb.top),
                        width: Math.max(ra.right, rb.right) - Math.min(ra.left, rb.left),
                        height: Math.max(ra.bottom, rb.bottom) - Math.min(ra.top, rb.top)
                      };
                      addIssue(
                        "OVERLAP",
                        a,
                        getSelector(a) + " overlaps " + getSelector(b) + " (" + Math.round(ix) + "x" + Math.round(iy) + "px)",
                        union
                      );
                    }
                  }
                }
              });

              return issues;
            }
            """;

    private static final String COUNT_FOCUSABLE_JS = """
            () => {
              const els = document.querySelectorAll(
                'a[href],button:not([disabled]),input:not([disabled]),select:not([disabled]),textarea:not([disabled]),[tabindex]:not([tabindex="-1"])'
              );
              let count = 0;
              els.forEach((el) => {
                const style = window.getComputedStyle(el);
                const r = el.getBoundingClientRect();
                if (style.display !== "none" && style.visibility !== "hidden" && r.width > 0 && r.height > 0) {
                  count++;
                }
              });
              return count;
            }
            """;

    private static final String CAPTURE_UNFOCUSED_JS = """
            () => {
              const skipAncestors = new Set(["HTML", "BODY", "FORM", "MAIN", "SECTION", "NAV", "HEADER", "FOOTER"]);
              const map = new WeakMap();

              function readState(el) {
                const s = window.getComputedStyle(el);
                return {
                  outline: s.outlineStyle + "|" + s.outlineWidth + "|" + s.outlineColor,
                  boxShadow: s.boxShadow || "none",
                  borderColor: s.borderTopColor + "|" + s.borderRightColor + "|" + s.borderBottomColor + "|" + s.borderLeftColor,
                  borderWidth: s.borderTopWidth + "|" + s.borderRightWidth + "|" + s.borderBottomWidth + "|" + s.borderLeftWidth,
                  bg: s.backgroundColor || ""
                };
              }

              const els = document.querySelectorAll(
                'a[href],button:not([disabled]),input:not([disabled]),select:not([disabled]),textarea:not([disabled]),[tabindex]:not([tabindex="-1"])'
              );
              els.forEach((el) => {
                let cur = el;
                let depth = 0;
                while (cur && cur.nodeType === 1 && depth <= 2) {
                  if (depth > 0 && skipAncestors.has(cur.tagName)) break;
                  if (!map.has(cur)) {
                    map.set(cur, readState(cur));
                  }
                  cur = cur.parentElement;
                  depth++;
                }
              });
              window.__localelensUnfocused = map;
              return true;
            }
            """;

    private static final String ACTIVE_ELEMENT_INFO_JS = """
            () => {
              const el = document.activeElement;
              if (!el || el === document.body || el === document.documentElement) {
                return { isBody: true };
              }
              function getSelector(node) {
                if (node.id) return "#" + node.id;
                const tag = node.tagName.toLowerCase();
                const name = node.getAttribute("name");
                if (name) return tag + '[name="' + name + '"]';
                const type = node.getAttribute("type");
                if (tag === "input" && type) return tag + '[type="' + type + '"]';
                const aria = node.getAttribute("aria-label");
                if (aria) return tag + '[aria-label="' + aria.slice(0, 30) + '"]';
                if (typeof node.className === "string" && node.className.trim()) {
                  const cls = node.className.trim().split(/\\s+/).slice(0, 2).join(".");
                  if (cls) return tag + "." + cls;
                }
                return tag;
              }
              function hasVisibleOutline(s) {
                const ow = parseFloat(s.outlineWidth || "0");
                const color = (s.outlineColor || "").replace(/\\s+/g, "");
                return s.outlineStyle !== "none" && ow > 0 && color !== "rgba(0,0,0,0)" && color !== "transparent";
              }
              function hasVisibleBorder(s) {
                return [s.borderTopWidth, s.borderRightWidth, s.borderBottomWidth, s.borderLeftWidth]
                  .some((w) => parseFloat(w || "0") > 0);
              }
              function readState(node) {
                const s = window.getComputedStyle(node);
                return {
                  hasOutline: hasVisibleOutline(s),
                  hasBorder: hasVisibleBorder(s),
                  outline: s.outlineStyle + "|" + s.outlineWidth + "|" + s.outlineColor,
                  boxShadow: s.boxShadow || "none",
                  borderColor: s.borderTopColor + "|" + s.borderRightColor + "|" + s.borderBottomColor + "|" + s.borderLeftColor,
                  borderWidth: s.borderTopWidth + "|" + s.borderRightWidth + "|" + s.borderBottomWidth + "|" + s.borderLeftWidth,
                  bg: s.backgroundColor || ""
                };
              }

              const unfocused = window.__localelensUnfocused;
              const skipAncestors = new Set(["HTML", "BODY", "FORM", "MAIN", "SECTION", "NAV", "HEADER", "FOOTER"]);
              let hasVisibleFocus = false;
              let cur = el;
              let depth = 0;
              while (cur && cur.nodeType === 1 && depth <= 2) {
                if (depth > 0 && skipAncestors.has(cur.tagName)) break;
                const after = readState(cur);
                const before = unfocused ? unfocused.get(cur) : null;
                if (after.hasOutline) {
                  hasVisibleFocus = true;
                  break;
                }
                if (before) {
                  const ringAdded = after.boxShadow !== "none" && after.boxShadow !== before.boxShadow;
                  const borderChanged = after.hasBorder &&
                    (after.borderColor !== before.borderColor || after.borderWidth !== before.borderWidth);
                  const bgChanged = depth === 0 && after.bg !== before.bg;
                  if (ringAdded || borderChanged || bgChanged) {
                    hasVisibleFocus = true;
                    break;
                  }
                } else if (after.boxShadow !== "none") {
                  hasVisibleFocus = true;
                  break;
                }
                cur = cur.parentElement;
                depth++;
              }

              const parts = [];
              let p = el;
              while (p && p.nodeType === 1 && p.tagName !== "BODY") {
                if (p.id) {
                  parts.unshift("#" + p.id);
                  break;
                }
                let idx = 1;
                let sib = p.previousElementSibling;
                while (sib) {
                  if (sib.tagName === p.tagName) idx++;
                  sib = sib.previousElementSibling;
                }
                parts.unshift(p.tagName.toLowerCase() + ":nth-of-type(" + idx + ")");
                p = p.parentElement;
              }

              const r = el.getBoundingClientRect();
              return {
                isBody: false,
                selector: getSelector(el),
                key: parts.join(">"),
                inDialog: Boolean(el.closest('[role="dialog"],dialog')),
                hasVisibleFocus,
                text: (el.innerText || el.value || el.getAttribute("aria-label") || "").trim().slice(0, 80),
                x: Math.round(r.left + window.scrollX),
                y: Math.round(r.top + window.scrollY),
                w: Math.round(r.width),
                h: Math.round(r.height)
              };
            }
            """;

    private static final String VISIBLE_ALERTS_JS = """
            () => {
              const out = [];
              const nodes = document.querySelectorAll('[role="alert"],.error,.invalid-feedback,[aria-live="assertive"],[id*="error" i]');
              nodes.forEach((el) => {
                const style = window.getComputedStyle(el);
                if (style.display === "none" || style.visibility === "hidden" || parseFloat(style.opacity) === 0) {
                  return;
                }
                const r = el.getBoundingClientRect();
                if (r.width <= 0 || r.height <= 0) return;
                const text = (el.innerText || "").trim().replace(/\\s+/g, " ");
                if (!text) return;
                const selector = el.id ? "#" + el.id : el.tagName.toLowerCase();
                out.push({
                  selector,
                  text: text.slice(0, 300),
                  x: Math.round(r.left + window.scrollX),
                  y: Math.round(r.top + window.scrollY),
                  w: Math.round(r.width),
                  h: Math.round(r.height)
                });
              });
              return out;
            }
            """;

    private static final String SUBMIT_FORMS_JS = """
            () => {
              let submitted = 0;
              const logoutPattern = /logout|log\\s*out|sign\\s*out|లాగ్\\s*అవుట్|लॉग\\s*आउट|வெளியேறு/i;
              const forms = Array.from(document.querySelectorAll("form")).slice(0, 3);
              for (const form of forms) {
                if ((form.getAttribute("role") || "").toLowerCase() === "search") continue;
                const action = (form.getAttribute("action") || "").trim();
                if (action && !action.startsWith("#") && !action.startsWith("javascript:")) {
                  continue;
                }
                const submitBtn = form.querySelector('button[type="submit"],input[type="submit"]');
                if (submitBtn && logoutPattern.test((submitBtn.innerText || submitBtn.value || ""))) {
                  continue;
                }
                if (form.querySelectorAll('input[type="search"]').length > 0 && form.querySelectorAll('input:not([type="search"])').length === 0) {
                  continue;
                }
                try {
                  if (typeof form.requestSubmit === "function") {
                    form.requestSubmit();
                  } else if (submitBtn) {
                    submitBtn.click();
                  } else {
                    form.dispatchEvent(new Event("submit", { bubbles: true, cancelable: true }));
                  }
                  submitted++;
                } catch (ignored) {
                }
              }
              return submitted;
            }
            """;

    private static final String HIGHLIGHT_JS = """
            (issues) => {
              const existing = document.getElementById("__localelens_overlay");
              if (existing) existing.remove();
              const root = document.createElement("div");
              root.id = "__localelens_overlay";
              root.style.position = "absolute";
              root.style.top = "0";
              root.style.left = "0";
              root.style.width = "0";
              root.style.height = "0";
              root.style.pointerEvents = "none";
              root.style.zIndex = "2147483647";
              document.body.appendChild(root);

              const palette = {
                HORIZONTAL_OVERFLOW:     { border: "3px solid #d97706", bg: "rgba(217,119,6,0.08)" },
                UNTRANSLATED_TEXT:       { border: "2px dashed #7c3aed", bg: "rgba(124,58,237,0.10)" },
                GLOSSARY_MISMATCH:       { border: "2px solid #2563eb", bg: "rgba(37,99,235,0.10)" },
                FORMAT_MISMATCH:         { border: "2px dashed #0d9488", bg: "rgba(13,148,136,0.10)" },
                VALIDATION_LANGUAGE:     { border: "2px solid #db2777", bg: "rgba(219,39,119,0.12)" },
                KEYBOARD_TRAP:           { border: "3px solid #991b1b", bg: "rgba(153,27,27,0.14)" },
                MISSING_FOCUS_INDICATOR: { border: "2px dotted #4f46e5", bg: "rgba(79,70,229,0.08)" }
              };

              for (const issue of issues) {
                let x = issue.x;
                let y = issue.y;
                let w = issue.w;
                let h = issue.h;
                if (issue.selector && issue.selector.startsWith("#")
                    && issue.type !== "OVERLAP" && issue.type !== "HORIZONTAL_OVERFLOW") {
                  try {
                    const targetEl = document.querySelector(issue.selector);
                    if (targetEl) {
                      const r = targetEl.getBoundingClientRect();
                      if (r.width > 0 && r.height > 0) {
                        x = Math.round(r.left + window.scrollX);
                        y = Math.round(r.top + window.scrollY);
                        w = Math.round(r.width);
                        h = Math.round(r.height);
                      }
                    }
                  } catch (ignored) {
                  }
                }
                const style = palette[issue.type] || { border: "2px solid #dc2626", bg: "rgba(220,38,38,0.12)" };
                const box = document.createElement("div");
                box.style.position = "absolute";
                box.style.left = x + "px";
                box.style.top = y + "px";
                box.style.width = Math.max(w, 8) + "px";
                box.style.height = Math.max(h, 8) + "px";
                box.style.border = style.border;
                box.style.background = style.bg;
                box.style.boxSizing = "border-box";
                root.appendChild(box);
              }
            }
            """;

    private final TestRunRepository testRunRepository;
    private final TestIssueRepository testIssueRepository;
    private final PageTargetRepository pageTargetRepository;
    private final GlossaryTermRepository glossaryTermRepository;
    private final DomSnapshotRepository domSnapshotRepository;
    private final ScreenshotEvidenceRepository screenshotEvidenceRepository;
    private final ReproductionTraceRepository reproductionTraceRepository;
    private final PseudoLocalizerService pseudoLocalizerService;
    private final LanguageAnalysisService languageAnalysisService;
    private final FormatAndRuleService formatAndRuleService;
    private final Path artifactsRoot;

    public PlaywrightScannerService(
            TestRunRepository testRunRepository,
            TestIssueRepository testIssueRepository,
            PageTargetRepository pageTargetRepository,
            GlossaryTermRepository glossaryTermRepository,
            DomSnapshotRepository domSnapshotRepository,
            ScreenshotEvidenceRepository screenshotEvidenceRepository,
            ReproductionTraceRepository reproductionTraceRepository,
            PseudoLocalizerService pseudoLocalizerService,
            LanguageAnalysisService languageAnalysisService,
            FormatAndRuleService formatAndRuleService,
            @Value("${localelens.artifacts-dir:../artifacts}") String artifactsDir
    ) {
        this.testRunRepository = testRunRepository;
        this.testIssueRepository = testIssueRepository;
        this.pageTargetRepository = pageTargetRepository;
        this.glossaryTermRepository = glossaryTermRepository;
        this.domSnapshotRepository = domSnapshotRepository;
        this.screenshotEvidenceRepository = screenshotEvidenceRepository;
        this.reproductionTraceRepository = reproductionTraceRepository;
        this.pseudoLocalizerService = pseudoLocalizerService;
        this.languageAnalysisService = languageAnalysisService;
        this.formatAndRuleService = formatAndRuleService;
        this.artifactsRoot = Path.of(artifactsDir).toAbsolutePath().normalize();
    }

    @Async("scanExecutor")
    public void runScanAsync(
            Long runId,
            Long projectId,
            String baseUrl,
            List<String> languages,
            boolean pseudoLocale,
            String languageStorageKey,
            String loginEmail,
            String loginPassword
    ) {
        TestRun run = testRunRepository.findById(runId).orElse(null);
        if (run == null) {
            log.warn("Scan requested for missing runId={}", runId);
            return;
        }

        run.setStatus(RunStatus.RUNNING);
        testRunRepository.save(run);

        String storageKey = languageStorageKey == null ? "" : languageStorageKey.trim();
        boolean useAutoLogin = loginEmail != null && !loginEmail.isBlank()
                && loginPassword != null && !loginPassword.isEmpty();
        Path storageStatePath = null;

        try {
            Path runDir = artifactsRoot.resolve("run-" + runId);
            Files.createDirectories(runDir);

            List<ScanTarget> targets = buildTargets(projectId, baseUrl);
            List<GlossaryTerm> allGlossaryTerms = glossaryTermRepository.findByProjectId(projectId);
            String targetOrigin = extractOrigin(baseUrl);

            List<String> scanLanguages = new ArrayList<>();
            boolean runPseudo = pseudoLocale;
            boolean hasEnglish = false;
            for (String lang : languages) {
                if ("pseudo".equalsIgnoreCase(lang)) {
                    runPseudo = true;
                } else if ("en".equalsIgnoreCase(lang)) {
                    hasEnglish = true;
                } else {
                    scanLanguages.add(lang.toLowerCase(Locale.ROOT));
                }
            }
            if (hasEnglish) {
                scanLanguages.add(0, "en");
            }

            Map<String, String> baselineEnglish = new HashMap<>();
            int totalChecks = 0;
            int passedChecks = 0;

            try (Playwright playwright = Playwright.create();
                 Browser browser = playwright.chromium().launch(new BrowserType.LaunchOptions().setHeadless(true))) {

                if (useAutoLogin) {
                    storageStatePath = Files.createTempFile("localelens-auth-", ".json");
                    performAutoLogin(browser, baseUrl, loginEmail.trim(), loginPassword, storageStatePath);
                }

                for (String lang : scanLanguages) {
                    List<GlossaryTerm> langGlossary = filterGlossaryByLanguage(allGlossaryTerms, lang);
                    for (int targetIndex = 0; targetIndex < targets.size(); targetIndex++) {
                        totalChecks++;
                        ScanTarget target = targets.get(targetIndex);
                        String targetKey = targetIndex + "|" + target.viewportLabel();
                        boolean passed = inspectAndSavePage(
                                browser,
                                run,
                                runDir,
                                target,
                                targetIndex,
                                lang,
                                false,
                                langGlossary,
                                baselineEnglish,
                                targetKey,
                                storageKey,
                                targetOrigin,
                                storageStatePath,
                                useAutoLogin
                        );
                        if (passed) {
                            passedChecks++;
                        }
                    }
                }

                if (runPseudo) {
                    for (int targetIndex = 0; targetIndex < targets.size(); targetIndex++) {
                        totalChecks++;
                        ScanTarget target = targets.get(targetIndex);
                        String targetKey = targetIndex + "|" + target.viewportLabel();
                        boolean passed = inspectAndSavePage(
                                browser,
                                run,
                                runDir,
                                target,
                                targetIndex,
                                "pseudo",
                                true,
                                List.of(),
                                baselineEnglish,
                                targetKey,
                                storageKey,
                                targetOrigin,
                                storageStatePath,
                                useAutoLogin
                        );
                        if (passed) {
                            passedChecks++;
                        }
                    }
                }
            }

            double passRate = totalChecks == 0 ? 100.0 : Math.round((passedChecks * 10000.0) / totalChecks) / 100.0;
            run.setPassRate(passRate);
            run.setStatus(RunStatus.COMPLETED);
            run.setFinishedAt(Instant.now());
            testRunRepository.save(run);
            log.info("Completed scan runId={} passRate={}% ({}/{} passed)", runId, passRate, passedChecks, totalChecks);

        } catch (Exception ex) {
            log.error("Scan failed for runId={}", runId, ex);
            run.setStatus(RunStatus.FAILED);
            run.setErrorMessage(truncate(ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage(), 1000));
            run.setFinishedAt(Instant.now());
            testRunRepository.save(run);
        } finally {
            if (storageStatePath != null) {
                try {
                    Files.deleteIfExists(storageStatePath);
                } catch (Exception ignored) {
                }
            }
        }
    }

    private void performAutoLogin(
            Browser browser,
            String baseUrl,
            String email,
            String password,
            Path storageStatePath
    ) {
        try (BrowserContext loginContext = browser.newContext(
                new Browser.NewContextOptions().setViewportSize(1280, 720)
        )) {
            Page page = loginContext.newPage();
            page.navigate(baseUrl);
            page.waitForLoadState(LoadState.LOAD);

            Locator passwordInput = page.locator("input[type='password']").first();
            passwordInput.waitFor(new Locator.WaitForOptions()
                    .setState(WaitForSelectorState.VISIBLE)
                    .setTimeout(8000));

            Locator emailInput = page.locator(
                    "input[type='email'], input[name*='email' i], input[placeholder*='email' i], input[type='text']"
            ).first();
            emailInput.fill(email);
            passwordInput.fill(password);

            Locator submitBtn = page.locator("button[type='submit'], input[type='submit']").first();
            if (submitBtn.count() > 0) {
                submitBtn.click();
            } else {
                passwordInput.press("Enter");
            }

            try {
                passwordInput.waitFor(new Locator.WaitForOptions()
                        .setState(WaitForSelectorState.HIDDEN)
                        .setTimeout(15000));
            } catch (Exception ex) {
                throw new IllegalStateException(
                        "Auto-login failed: login form remained visible after submitting credentials."
                );
            }

            try {
                page.waitForLoadState(LoadState.NETWORKIDLE,
                        new Page.WaitForLoadStateOptions().setTimeout(5000));
            } catch (Exception ignored) {
            }
            page.waitForTimeout(400);

            loginContext.storageState(new BrowserContext.StorageStateOptions().setPath(storageStatePath));
            log.info("Auto-login succeeded for baseUrl={}", baseUrl);
        }
    }

    private boolean inspectAndSavePage(
            Browser browser,
            TestRun run,
            Path runDir,
            ScanTarget target,
            int targetIndex,
            String languageCode,
            boolean isPseudo,
            List<GlossaryTerm> glossaryTerms,
            Map<String, String> baselineEnglish,
            String targetKey,
            String languageStorageKey,
            String targetOrigin,
            Path storageStatePath,
            boolean usedAutoLogin
    ) {
        String storageLang = isPseudo ? "en" : languageCode;
        boolean useLocalStorage = !languageStorageKey.isBlank();
        String targetUrl = useLocalStorage ? target.url() : buildLocalizedUrl(target.url(), storageLang);
        String localeTag = isPseudo ? "en-IN" : LOCALE_TAGS.getOrDefault(languageCode, languageCode);
        List<String> consoleErrors = new ArrayList<>();

        Browser.NewContextOptions ctxOptions = new Browser.NewContextOptions()
                .setViewportSize(target.width(), target.height())
                .setLocale(localeTag);
        if (storageStatePath != null) {
            ctxOptions.setStorageStatePath(storageStatePath);
        }

        try (BrowserContext context = browser.newContext(ctxOptions)) {
            if (useLocalStorage) {
                String originGuard = targetOrigin != null
                        ? "if (window.location.origin === " + jsStringLiteral(targetOrigin) + ") { "
                        : "{ ";
                context.addInitScript(
                        "(() => { try { " + originGuard
                                + "window.localStorage.setItem("
                                + jsStringLiteral(languageStorageKey) + ", "
                                + jsStringLiteral(storageLang) + "); } } catch (e) {} })();"
                );
            }

            Page page = context.newPage();
            page.onConsoleMessage(msg -> {
                if ("error".equals(msg.type())) {
                    consoleErrors.add(msg.text());
                }
            });
            page.onPageError(consoleErrors::add);

            page.navigate(targetUrl);
            page.waitForLoadState(LoadState.LOAD);
            try {
                page.waitForLoadState(LoadState.NETWORKIDLE,
                        new Page.WaitForLoadStateOptions().setTimeout(5000));
            } catch (Exception ignored) {
            }
            page.evaluate("() => document.fonts ? document.fonts.ready : Promise.resolve()");
            page.waitForTimeout(300);

            if (isPseudo) {
                List<?> rawTexts = (List<?>) page.evaluate(EXTRACT_TEXT_NODES_JS);
                List<String> originals = new ArrayList<>();
                if (rawTexts != null) {
                    for (Object item : rawTexts) {
                        originals.add(String.valueOf(item));
                    }
                }
                List<String> pseudoTexts = pseudoLocalizerService.transformBatch(originals);
                page.evaluate(APPLY_TEXT_NODES_JS, pseudoTexts);
                page.evaluate("() => new Promise(r => requestAnimationFrame(() => requestAnimationFrame(r)))");
            }

            List<?> rawSnapshot = (List<?>) page.evaluate(SNAPSHOT_JS);
            DomSnapshot snapshot = new DomSnapshot();
            snapshot.setRunId(run.getId());
            snapshot.setPageUrl(targetUrl);
            snapshot.setLanguageCode(languageCode);
            snapshot.setViewportLabel(target.viewportLabel());
            snapshot.setElements(convertElements(rawSnapshot));
            domSnapshotRepository.save(snapshot);

            List<IssueCandidate> allIssues = new ArrayList<>();

            // 1. Layout defects (overflow, truncation, overlap)
            List<?> rawLayoutIssues = (List<?>) page.evaluate(DETECT_JS);
            if (rawLayoutIssues != null) {
                for (Object item : rawLayoutIssues) {
                    Map<?, ?> m = (Map<?, ?>) item;
                    allIssues.add(buildCandidate(
                            String.valueOf(m.get("type")),
                            String.valueOf(m.get("selector")),
                            String.valueOf(m.get("text")),
                            String.valueOf(m.get("details")),
                            toInt(m.get("x")),
                            toInt(m.get("y")),
                            toInt(m.get("w")),
                            toInt(m.get("h"))
                    ));
                }
            }

            // 2. NLP untranslated text, glossary, and locale date/currency format checks
            List<?> rawAuditElements = (List<?>) page.evaluate(EXTRACT_AUDIT_ELEMENTS_JS);
            if ("en".equals(languageCode) && !isPseudo) {
                if (rawAuditElements != null) {
                    for (Object item : rawAuditElements) {
                        Map<?, ?> el = (Map<?, ?>) item;
                        String stableKey = String.valueOf(el.get("stableKey"));
                        baselineEnglish.put(targetKey + "::" + stableKey, String.valueOf(el.get("text")));
                    }
                }
            } else if (!isPseudo && rawAuditElements != null) {
                for (Object item : rawAuditElements) {
                    Map<?, ?> el = (Map<?, ?>) item;
                    String stableKey = String.valueOf(el.get("stableKey"));
                    String selector = String.valueOf(el.get("selector"));
                    String text = String.valueOf(el.get("text"));
                    int x = toInt(el.get("x"));
                    int y = toInt(el.get("y"));
                    int w = toInt(el.get("w"));
                    int h = toInt(el.get("h"));

                    TextFinding untranslated = languageAnalysisService.checkUntranslated(languageCode, text);
                    if (untranslated != null) {
                        allIssues.add(buildCandidate(untranslated.type(), selector, text, untranslated.details(), x, y, w, h));
                    }

                    String baselineText = baselineEnglish.get(targetKey + "::" + stableKey);
                    for (TextFinding finding : languageAnalysisService.checkGlossary(languageCode, text, baselineText, glossaryTerms)) {
                        allIssues.add(buildCandidate(finding.type(), selector, text, finding.details(), x, y, w, h));
                    }

                    for (TextFinding formatFinding : formatAndRuleService.checkFormatting(languageCode, text)) {
                        allIssues.add(buildCandidate(formatFinding.type(), selector, text, formatFinding.details(), x, y, w, h));
                    }
                }
            }

            // 3. Keyboard navigation check (Tab focus trap & missing focus indicator)
            if (!isPseudo) {
                runKeyboardCheck(page, allIssues);
            }

            // 4. Form validation message language check (non-English, non-pseudo locales)
            if (!isPseudo && !"en".equals(languageCode)) {
                runFormValidationCheck(page, languageCode, allIssues);
            }

            if (!allIssues.isEmpty()) {
                List<Object> highlightPayload = new ArrayList<>(allIssues.size());
                for (IssueCandidate c : allIssues) {
                    Map<String, Object> map = new LinkedHashMap<>();
                    map.put("type", c.type());
                    map.put("selector", c.selector());
                    map.put("text", c.text());
                    map.put("details", c.details());
                    map.put("x", c.x());
                    map.put("y", c.y());
                    map.put("w", c.w());
                    map.put("h", c.h());
                    highlightPayload.add(map);
                }
                page.evaluate(HIGHLIGHT_JS, highlightPayload);
            }

            String fileName = "p" + targetIndex + "-" + safeSlug(languageCode) + "-" + safeSlug(target.viewportLabel()) + ".png";
            Path screenshotPath = runDir.resolve(fileName);
            page.screenshot(new Page.ScreenshotOptions().setPath(screenshotPath).setFullPage(true));

            ScreenshotEvidence evidence = new ScreenshotEvidence();
            evidence.setRunId(run.getId());
            evidence.setPageUrl(targetUrl);
            evidence.setLanguageCode(languageCode);
            evidence.setViewportLabel(target.viewportLabel());
            evidence.setFilePath(screenshotPath.toString());
            ScreenshotEvidence savedEvidence = screenshotEvidenceRepository.save(evidence);

            for (IssueCandidate c : allIssues) {
                TestIssue issue = new TestIssue();
                issue.setRun(run);
                issue.setPageUrl(targetUrl);
                issue.setLanguageCode(languageCode);
                issue.setViewportLabel(target.viewportLabel());
                issue.setElementSelector(truncate(c.selector(), 300));
                issue.setSampleText(truncate(c.text(), 300));
                issue.setIssueType(c.type());
                issue.setSeverity(mapSeverity(c.type()));
                issue.setDetails(truncate(c.details(), 1000));
                issue.setScreenshotId(savedEvidence.getId());
                TestIssue savedIssue = testIssueRepository.save(issue);

                List<String> steps = new ArrayList<>();
                steps.add("Set browser viewport to " + target.width() + "x" + target.height() + " and locale to " + localeTag);
                if (usedAutoLogin) {
                    steps.add("Authenticate session using provided test credentials and reuse storageState");
                }
                if (useLocalStorage) {
                    steps.add("Set localStorage[\"" + languageStorageKey + "\"] = \"" + storageLang + "\" before navigation");
                }
                steps.add("Navigate to " + targetUrl);
                steps.add("Wait for page load, network idle, and document.fonts.ready");
                if (isPseudo) {
                    steps.add("Inject pseudo-localized (expanded, accented, bracketed) strings into visible DOM text nodes");
                }
                if ("VALIDATION_LANGUAGE".equals(c.type())) {
                    steps.add("Submit empty form to trigger validation message");
                } else if ("KEYBOARD_TRAP".equals(c.type()) || "MISSING_FOCUS_INDICATOR".equals(c.type())) {
                    steps.add("Press Tab repeatedly across focusable controls");
                }
                steps.add("Inspect selector " + c.selector() + " (" + c.type() + ": " + c.details() + ")");

                ReproductionTrace trace = new ReproductionTrace();
                trace.setRunId(run.getId());
                trace.setIssueId(savedIssue.getId());
                trace.setSteps(steps);
                trace.setConsoleErrors(new ArrayList<>(consoleErrors));
                reproductionTraceRepository.save(trace);
            }

            return allIssues.isEmpty();
        }
    }

    private void runKeyboardCheck(Page page, List<IssueCandidate> allIssues) {
        int focusableCount = toInt(page.evaluate(COUNT_FOCUSABLE_JS));
        if (focusableCount == 0) {
            return;
        }

        page.evaluate("() => { if (document.activeElement && document.activeElement.blur) document.activeElement.blur(); delete window.__localelensUnfocused; window.scrollTo(0, 0); }");
        page.waitForTimeout(100);
        page.evaluate(CAPTURE_UNFOCUSED_JS);

        Set<String> seenKeys = new HashSet<>();
        String prevKey = null;
        int maxTabs = Math.min(Math.max(focusableCount + 1, 2), 16);

        for (int i = 0; i < maxTabs; i++) {
            page.keyboard().press("Tab");
            page.waitForTimeout(100);
            Map<?, ?> info = (Map<?, ?>) page.evaluate(ACTIVE_ELEMENT_INFO_JS);
            if (info == null || Boolean.TRUE.equals(info.get("isBody"))) {
                prevKey = null;
                continue;
            }

            String key = String.valueOf(info.get("key"));
            String selector = String.valueOf(info.get("selector"));
            String text = String.valueOf(info.get("text"));
            boolean inDialog = Boolean.TRUE.equals(info.get("inDialog"));
            boolean hasVisibleFocus = Boolean.TRUE.equals(info.get("hasVisibleFocus"));
            int x = toInt(info.get("x"));
            int y = toInt(info.get("y"));
            int w = toInt(info.get("w"));
            int h = toInt(info.get("h"));

            if (focusableCount > 1 && !inDialog && key.equals(prevKey)) {
                String trapId = "TRAP|" + key;
                if (seenKeys.add(trapId)) {
                    allIssues.add(buildCandidate(
                            "KEYBOARD_TRAP",
                            selector,
                            text,
                            "Focus remained trapped on '" + selector + "' after pressing Tab",
                            x, y, w, h
                    ));
                }
                break;
            }

            if (!hasVisibleFocus) {
                String focusId = "FOCUS|" + key;
                if (seenKeys.add(focusId)) {
                    allIssues.add(buildCandidate(
                            "MISSING_FOCUS_INDICATOR",
                            selector,
                            text,
                            "Element '" + selector + "' lacks a visible outline, box-shadow, or border focus change",
                            x, y, w, h
                    ));
                }
            }

            prevKey = key;
        }
        page.evaluate("() => { if (document.activeElement && document.activeElement.blur) document.activeElement.blur(); delete window.__localelensUnfocused; }");
    }

    private void runFormValidationCheck(Page page, String languageCode, List<IssueCandidate> allIssues) {
        List<?> before = (List<?>) page.evaluate(VISIBLE_ALERTS_JS);
        Set<String> existingAlerts = new HashSet<>();
        if (before != null) {
            for (Object item : before) {
                Map<?, ?> m = (Map<?, ?>) item;
                existingAlerts.add(m.get("selector") + "|" + m.get("text"));
            }
        }

        int submitted = toInt(page.evaluate(SUBMIT_FORMS_JS));
        if (submitted == 0) {
            return;
        }

        page.waitForTimeout(150);
        List<?> after = (List<?>) page.evaluate(VISIBLE_ALERTS_JS);
        if (after == null) {
            return;
        }

        for (Object item : after) {
            Map<?, ?> m = (Map<?, ?>) item;
            String selector = String.valueOf(m.get("selector"));
            String text = String.valueOf(m.get("text"));
            String alertKey = selector + "|" + text;
            if (existingAlerts.contains(alertKey)) {
                continue;
            }

            TextFinding finding = languageAnalysisService.checkUntranslated(languageCode, text);
            if (finding != null) {
                allIssues.add(buildCandidate(
                        "VALIDATION_LANGUAGE",
                        selector,
                        text,
                        "Form validation message language mismatch: " + finding.details(),
                        toInt(m.get("x")),
                        toInt(m.get("y")),
                        toInt(m.get("w")),
                        toInt(m.get("h"))
                ));
            }
        }
    }

    private IssueCandidate buildCandidate(
            String type,
            String selector,
            String text,
            String details,
            int x,
            int y,
            int w,
            int h
    ) {
        String safeText = text == null ? "" : (text.length() <= 120 ? text : text.substring(0, 120));
        return new IssueCandidate(type, selector, safeText, details, x, y, w, h);
    }

    private List<GlossaryTerm> filterGlossaryByLanguage(List<GlossaryTerm> allTerms, String languageCode) {
        List<GlossaryTerm> matches = new ArrayList<>();
        String target = languageCode.trim().toLowerCase(Locale.ROOT);
        for (GlossaryTerm term : allTerms) {
            if (term.getLanguageCode() != null && target.equals(term.getLanguageCode().trim().toLowerCase(Locale.ROOT))) {
                matches.add(term);
            }
        }
        return matches;
    }

    private List<ScanTarget> buildTargets(Long projectId, String baseUrl) {
        List<PageTarget> pages = pageTargetRepository.findByProjectId(projectId);
        if (pages.isEmpty()) {
            return List.of(
                    new ScanTarget(baseUrl, "desktop", 1280, 720),
                    new ScanTarget(baseUrl, "mobile", 375, 812)
            );
        }
        List<ScanTarget> targets = new ArrayList<>();
        for (PageTarget page : pages) {
            String resolvedUrl = resolveRouteUrl(baseUrl, page.getRoutePath());
            String vpLabel = page.getViewportWidth() + "x" + page.getViewportHeight();
            targets.add(new ScanTarget(resolvedUrl, vpLabel, page.getViewportWidth(), page.getViewportHeight()));
        }
        return targets;
    }

    private String resolveRouteUrl(String baseUrl, String routePath) {
        if (routePath == null || routePath.isBlank() || "/".equals(routePath.trim())) {
            return baseUrl;
        }
        String trimmed = routePath.trim();
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://") || trimmed.startsWith("file://")) {
            return trimmed;
        }
        String cleanBase = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        String cleanRoute = trimmed.startsWith("/") ? trimmed : "/" + trimmed;
        return cleanBase + cleanRoute;
    }

    private String buildLocalizedUrl(String url, String lang) {
        if (url.contains("lang=")) {
            return url;
        }
        String separator = url.contains("?") ? "&" : "?";
        return url + separator + "lang=" + lang;
    }

    private String extractOrigin(String baseUrl) {
        try {
            URI uri = URI.create(baseUrl);
            String scheme = uri.getScheme();
            String host = uri.getHost();
            if (scheme == null || host == null) return null;
            if (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)) return null;
            int port = uri.getPort();
            return port > 0 ? scheme + "://" + host + ":" + port : scheme + "://" + host;
        } catch (Exception ignored) {
            return null;
        }
    }

    private String jsStringLiteral(String value) {
        String escaped = value
                .replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\r", "\\r")
                .replace("\n", "\\n")
                .replace("\u2028", "\\u2028")
                .replace("\u2029", "\\u2029");
        return "\"" + escaped + "\"";
    }

    private IssueSeverity mapSeverity(String issueType) {
        return switch (issueType) {
            case "HORIZONTAL_OVERFLOW", "KEYBOARD_TRAP" -> IssueSeverity.CRITICAL;
            case "OVERLAP", "TRUNCATION", "GLOSSARY_MISMATCH", "VALIDATION_LANGUAGE" -> IssueSeverity.HIGH;
            default -> IssueSeverity.MEDIUM;
        };
    }

    private List<DomElement> convertElements(List<?> rawSnapshot) {
        List<DomElement> elements = new ArrayList<>();
        if (rawSnapshot == null) {
            return elements;
        }
        for (Object item : rawSnapshot) {
            Map<?, ?> m = (Map<?, ?>) item;
            elements.add(new DomElement(
                    String.valueOf(m.get("selector")),
                    String.valueOf(m.get("tagName")),
                    String.valueOf(m.get("text")),
                    toDouble(m.get("x")),
                    toDouble(m.get("y")),
                    toDouble(m.get("width")),
                    toDouble(m.get("height")),
                    toDouble(m.get("scrollWidth")),
                    toDouble(m.get("clientWidth")),
                    toDouble(m.get("scrollHeight")),
                    toDouble(m.get("clientHeight")),
                    String.valueOf(m.get("overflowX")),
                    String.valueOf(m.get("overflowY"))
            ));
        }
        return elements;
    }

    private double toDouble(Object value) {
        return value instanceof Number n ? n.doubleValue() : 0.0;
    }

    private int toInt(Object value) {
        return value instanceof Number n ? n.intValue() : 0;
    }

    private String safeSlug(String value) {
        return value.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_-]", "_");
    }

    private String truncate(String value, int maxLen) {
        if (value == null) return "";
        return value.length() <= maxLen ? value : value.substring(0, maxLen);
    }
}