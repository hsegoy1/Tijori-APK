# Tijori — Native AMOLED Android App (Samsung S24 Ultra)

100% native Kotlin + Jetpack Compose Android app (zero WebView, zero website wrapper) connected directly to your existing `tijori-11a51` Firestore database.

## Key Features
- **Offline-First Local SQLite + Automatic WorkManager Sync:** Log, edit, delete, and pay rent offline; syncs automatically to Firestore when online.
- **Offline Bill Scanner Queue:** Snap receipts offline (stored in app-private storage, never cluttering Samsung Gallery). WorkManager scans them automatically when back online and notifies you to confirm Bank vs. Credit Card / Split.
- **2 Native Home-Screen Widgets:** `Tijori · Daily Pulse (4×2)` and `Tijori · Quick Capture (4×1)` with 1-tap offline habit logging.
- **First-Class Bikram Sambat Rent Ledger & People FIFO Splits:** Full BS calendar, monthly rent history, auto-advance rollover payments, and partial-payment FIFO tracking.
- **AI Insights & Ask AI:** Daily/Weekly/Monthly Health Score, collapsed-by-default accordions, and live regeneration via Gemini 2.5 + OpenRouter fallback.
