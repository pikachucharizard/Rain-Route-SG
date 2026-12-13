# Rain Route SG

Android app that warns you about rain on the way to your destination, using NEA's
Rain Areas radar (weather.gov.sg, updated every 5 minutes) and NEA forecasts (data.gov.sg).

## What it does
- **Destination from Google Maps**: in Google Maps tap a place → Share → *Rain Route SG*.
  Or type a place name / postal code in the app.
- **Check rain now**: gets your GPS location, gets the driving route (OSRM), and scans the
  latest NEA radar image along the whole route and at the destination.
  Tells you: rain on route (how far ahead, ~minutes), how heavy, rain near your route,
  rain at / near the destination, plus NEA's 2-hour forecast for the destination area.
  Shows a map with the radar, your route (white), you (green) and destination (red).
- **Start trip + open Google Maps**: starts Google Maps navigation and keeps checking every
  5 minutes in the background. Notifies you when rain appears, gets heavier, or clears.
  Stops by itself when you arrive (within 300 m) or after 4 hours.
- **Daily forecast**: NEA 24-hour forecast + 4-day outlook in the app, and a 7:00 AM notification.

Intensity levels (from NEA radar colours): Light (cyan/green) · Moderate (yellow/orange) ·
Heavy (red) · Very heavy (purple/magenta).

## Build (GitHub Actions, no Android Studio)
1. Create a new GitHub repo, e.g. `Rain-Route-SG`.
2. Upload **everything in this folder**, keeping the folder structure — including
   `.github/workflows/build.yml` and `app/debug.keystore`.
   (Web upload tip: if the `.github` folder doesn't come through on drag-and-drop, use
   *Add file → Create new file* and type `.github/workflows/build.yml` as the name, then paste the contents.)
3. Go to **Actions** → *Build APK* → wait for the green tick → download `RainRouteSG-apk`.
4. Unzip, install `app-debug.apk` on the phone.

## First run on the phone
- Allow **Location** ("While using the app" is enough) and **Notifications**.
- Huawei: Settings → Battery → App launch → Rain Route SG → **Manage manually**, turn on
  *Auto-launch*, *Secondary launch* and *Run in background*. Otherwise EMUI may kill the
  background checks during a trip.

## Data sources
- Radar: `https://www.weather.gov.sg/files/rainarea/50km/v2/dpsri_70km_<YYYYMMDDHHmm>0000dBR.dpsri.png`
- 2-hr / 24-hr / 4-day: `https://api-open.data.gov.sg/v2/real-time/api/...`
- Routing: OSRM public server (falls back to a straight line if unavailable)
