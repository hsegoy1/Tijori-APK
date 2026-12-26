# Tijori (v2.7.0) — Native AMOLED Android App (Samsung S24 Ultra)

100% native Kotlin + Jetpack Compose Android app (zero WebView, zero website wrapper) connected directly to your `tijori-11a51` Firestore database.

## Key Features
- **Offline-First SQLite + WorkManager Sync:** Log, edit, delete, and pay rent offline; syncs automatically to Firestore when online with targeted local reloads.
- **Face + Fingerprint Instant Unlock & S24 Haptics:** Simultaneous biometric unlock (`BIOMETRIC_STRONG | BIOMETRIC_WEAK`), 4-digit PIN fallback, and tactile One UI haptics across navigation, lock screen, and actions.
- **Finance ↔ Kitchen Bridge:**
  - **Personal Price Memory & Smart Cart:** Auto-learns grocery prices from scanned receipts and manual `Set Rs.` entries, estimates Smart Shop cart totals, and flags price hikes (`≥10%`).
  - **1-Tap Restock & Food ROI:** `Home food` expenses suggest Kitchen restocks; **Kitchen → Today** tracks 30-day Home vs. Outside spend, cost per meal, and Rs./100g protein.
- **ATM Cash Envelope & `NMB_ALERT` / SMS Radar:** Auto-detects `CWD ATM @ ...` withdrawals (`Bank → ATM Cash`, 0 spend yet), extracts ATM location, tracks piece-by-piece `"cash"` spending, and includes **Wallet check** reconciliation.
- **Tally & Bank/Wallet Capture:** Drop/share PDF, Excel, or Nabil CC statements; opt-in SMS & push-notification capture (`eSewa`, `Khalti`, `Fonepay`, `NMB`, `Nabil`).
- **Daily AI Cleanup & 30-Day Forecast:** Once-a-day hygiene pass with **Needs Attention** review/undo, recurring bills tracking, and **Safe to Spend** 30-day cashflow forecast.
- **Bikram Sambat Rent Ledger & People FIFO Splits:** Full BS calendar, monthly rent history, auto-advance rollover payments, shareable BS rent summary cards, and minimal eSewa QR cards.
- **Voice Quick-Log & Offline Bill Scanner Queue:** Speak expenses (`"chiya 80 cash"`) in Quick Log, or snap receipts offline (app-private storage) for background AI scanning.
- **5 Native Home-Screen Widgets & Quick Tile:** `Quick Money (1×1)`, `Quick Meal (1×1)`, `Finance Radar (4×2)`, `Today Chef (4×2)`, `Smart Shop (4×2)`, plus a Quick Settings tile.
- **AI Insights & Ask AI:** Daily/Weekly/Monthly Personal CA briefs and live regeneration via Gemini + OpenRouter fallback.
