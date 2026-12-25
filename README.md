# LocaleLens — Multilingual Software Quality Testing Engine

LocaleLens is an automated multilingual web QA engine that uses Playwright (headless Chromium) to scan browser-rendered web applications and surface localization, layout, and terminology issues across languages and viewports.

## Features

- **Project & Scan Management:** Register any reachable `http://`, `https://`, or `file://` web application, configure custom page routes and viewports (defaults to `1280×720` desktop and `375×812` mobile), and manage glossary terminology rules.
- **Multilingual & Pseudo-Locale Scanning:** Runs automated checks across English (`en`), Telugu (`te`), Hindi (`hi`), Tamil (`ta`), and a pseudo-locale stress pass (expanded, accented, and bracketed strings).
- **SPA & Authenticated Flow Support:** Supports custom `localStorage` language keys and optional login credentials held strictly in memory during scans (never persisted to MySQL).
- **Dashboard & Analytics:** Tracks pass rate, run status, total and critical issue counts, severity/language/type breakdowns, and recent test runs.
- **Issues & Side-by-Side Comparison:** Filter findings by language, severity (`CRITICAL`, `HIGH`, `MEDIUM`, `LOW`), issue type, or search query; inspect baseline (`en`) vs. target screenshots alongside reproduction steps and console errors.
- **DOM Diff & Utilities:** Cross-language element width/height delta tracking against the English baseline, a pseudo-localization tester that preserves placeholders like `{{name}}`, and an offline Lingua language detector across `en`, `te`, `hi`, and `ta`.
- **CI Quality Gate & Export:** Evaluate pass/fail release gates against a configurable maximum critical issue limit, export full run reports as JSON, and copy a ready-to-use GitHub Actions workflow snippet.
- **Theme Support:** Dark, Light, and System theme toggles with live API/database health monitoring (`API · MySQL · Mongo`).

## Tech Stack

- **Backend:** Spring Boot, Maven, Playwright (headless Chromium), Lingua language detector
- **Frontend:** Angular (proxy-routed `/api/v1` via `proxy.conf.json`)
- **Databases:** MySQL 9.7 and MongoDB 8.0 (via Docker Compose)

## Project Structure

- `backend/` — Spring Boot REST API and Playwright scanning engine
- `frontend/` — Angular dashboard UI
- `infra/` — Docker Compose setup for MySQL 9.7 (`3307:3306`) and MongoDB 8.0 (`27018:27017`)

## Running Locally

1. **Start databases (Docker):**
   ```bash
   cd infra
   docker compose up -d
