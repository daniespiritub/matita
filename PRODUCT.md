# Product

<!-- impeccable:product-schema 1 -->

## Platform

android

## Users

Everyone, with equal priority (confirmed 2026-12-14): children (5–12), students and working adults, and older people, including people with little experience using phones. They open, read, write, fill in, sign, scan and send everyday documents (letters, school work, forms, receipts, contracts, presentations) on their own phone, often a low-cost one, frequently arriving from WhatsApp or e-mail with a file someone sent them.

## Product Purpose

Matita (Italian for "pencil") is a complete office suite for Android — text documents, spreadsheets, presentations, PDF tools and a document scanner — that is free forever, with no ads, no subscriptions, no accounts and no paywalled features, and that works offline. Success: a person with little phone experience can open, read, sign and share a document without outside help, while a student or professional can still do real work.

## Positioning

The only office suite in its class that is simultaneously free of ads and paywalls, account-free, offline, open source (GPL-3.0-or-later), and adapts its presentation to the person (simple / balanced / advanced modes chosen at first run from age, changeable at any time) without removing any capability. Every edit preserves the untouched parts of the original Office file.

## Operating Context

- Files arrive through Android's share/open intents (WhatsApp, Gmail, Downloads) or the system file picker; the app's own "My documents" library, bin and protected folder hold what it creates.
- Typical tasks: sign a PDF and send it back by WhatsApp; scan a paper; write a letter; fix a value in a spreadsheet; present slides.
- Used on phones (portrait and landscape) and tablets; light and dark system themes; often outdoors or with poor eyesight.

## Capabilities and Constraints

- Engines: Apache POI (DOCX/DOC import/TXT, XLSX/XLS/CSV, PPTX) and PdfBox-Android; Android PdfRenderer; CameraX scanner with in-house edge detection; Tesseract (offline OCR, spa/ita/eng bundled).
- Three interface modes share the same tools; switching modes changes presentation only. The mode is never changed automatically after first run.
- Languages at launch: Spanish, Italian, English (all strings in resources).
- GitHub build: internet only for optional self-updates from the public release channel. Google Play build: no internet permission at all. No analytics, no data upload.
- ODT/ODS/ODP, RTF and old PPT open as Word/Excel/PowerPoint copies (look, lists, tables, pictures, formulas, slide layout kept); ODT and ODS can be saved back. ODP/PPT/RTF are not written back.
- Not yet available (must not be implied): local AI, exact Office pagination, cryptographic digital signatures, moving/resizing pictures and table columns in DOCX, OCR of photos for search inside documents.

## Brand Commitments

- Name: **Matita**. Independent brand (confirmed): DaniVex appears only as the author in About and in the support links (Ko-fi ko-fi.com/danivex, Instagram instagram.com/dani.bpe, GitHub star when the repository exists).
- A new, original logo for Matita is wanted (confirmed). No logos, icons or trade dress from WPS Office, Microsoft or other suites.
- Visual commitment (user, 2026-12-14): modern, clean and professional, at the craft level of current Google apps (Files, Docs) and Notion: generous space, careful typography, thin outlined icons, colour used sparingly. No drawn metaphors or illustrated objects in the interface; the pencil-set world was tried and rejected as childish, overloaded and badly coloured.
- Voice: plain, warm, natural language; never technical when a plain phrase exists ("Extract text from a photo", not "OCR").

## Evidence on Hand

- Real on-device screenshots: `docs/img/interfaz-v0.1.png`; test results in `docs/06-pruebas.md`.
- No testimonials, user counts, press or ratings exist; none may be invented.

## Product Principles

1. Same power for everyone; only the presentation adapts.
2. Never lose the user's work: originals are not overwritten by PDF tools, every save is atomic, unsaved changes are recoverable.
3. Honest by default: unsupported features are stated, never simulated.
4. Private by construction: nothing about the person or their documents leaves the phone.
5. Calm confidence: a free tool that feels as trustworthy and finished as a paid one.

## Accessibility & Inclusion

TalkBack, scalable text (system scale × in-app scale, simple mode starts larger), high-contrast themes, reduced motion, touch targets ≥ 48 dp (≥ 56–76 dp for primary actions in simple mode), icons always paired with text, confirmations before destructive actions, plain-language errors.
