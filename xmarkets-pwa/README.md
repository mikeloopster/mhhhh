# XMARKETS / Atherax Pay — Standalone PWA (ARM64 Chromebook Edition)

This folder is an installable **Progressive Web App (PWA)** version of XMARKETS designed to run in Chrome on **ARM64 Chromebooks that do NOT have Play Store or Android app support**, as well as Windows, macOS, Linux, and mobile browsers.

No build step or Android runtime is required.

## Quick Setup (2 Minutes)

### Option 1: Host Free over HTTPS (Recommended for Chromebook Install)
Upload the contents of this folder to any free static HTTPS host:
- **Cloudflare Pages** (drag-and-drop zip/folder)
- **Netlify Drop** (`https://app.netlify.com/drop`)
- **GitHub Pages**
- **Firebase Hosting** (`firebase deploy --only hosting`)

Once live over HTTPS:
1. Open your HTTPS URL in **Chrome** on your ARM64 Chromebook.
2. Click the **Install** icon in the right side of the Chrome address bar (or click **Install App** inside the sidebar/Settings).
3. XMARKETS launches in its own standalone app window from your Chromebook launcher and caches its app shell for fast offline loading.

### Option 2: Run Locally on a Computer
```bash
cd xmarkets-pwa
python3 -m http.server 8080
```
Open `http://localhost:8080` in Chrome.

## Connecting Live M-Pesa Features
1. Open the **Settings** tab inside the PWA.
2. The backend URL is permanently locked to `https://subtropical-chimingly-edwin.ngrok-free.dev`.
3. Click **Test Locked Server Health** to verify `/health` responds.
4. For authenticated live routes (`/api/transfer`, `/api/transfers`), paste your Firebase ID Token in **Settings** (stored in `sessionStorage` only — cleared when the tab closes).
5. **Security Note:** Never put Daraja Consumer Keys, Secrets, Passkeys, or Admin passwords in this frontend folder. Keep all secrets strictly in your backend server environment variables.

## Support
- Email: `pockettradingecox@gmail.com`
- Phone: `+254 706555747`
- Instagram: `@xmar_kets`
- Website: `https://www.x-markets.co.ke`
