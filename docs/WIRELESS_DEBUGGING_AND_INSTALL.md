# Wireless Debugging & App Install Guide

Quick reference for connecting your Android phone over Wi-Fi and installing **ChargeWatt** (`com.aipos.chargewatt`) from the repository root.

---

## Every Time You Install the App

Make sure your phone and PC are on the **same Wi-Fi network**.

### 1. Check the current IP & port on your phone
1. Open **Settings** → **System** → **Developer options** → **Wireless debugging**.
2. Make sure **Wireless debugging** is **ON**.
3. Note the **IP address & port** shown on that screen (for example, `192.168.1.42:41855`).
   > The port changes whenever you toggle Wireless debugging off/on or restart your phone.

### 2. Connect from PowerShell
```powershell
adb connect <IP>:<PORT>
adb devices
```
Verify your phone appears with status `device`.

### 3. Build & install ChargeWatt
```powershell
cd <path-to-ChargeWatt>
.\gradlew.bat installDebug
```
*(If your phone is already connected from earlier in the same session, you can skip steps 1–2 and just run `.\gradlew.bat installDebug`.)*

### 4. Launch the app (optional)
```powershell
adb shell monkey -p com.aipos.chargewatt -c android.intent.category.LAUNCHER 1
```

---

## One-Time Pairing (New Phone or After Reset)

You only need to do this once per PC/phone pair:

1. On your phone, enable Developer options (**Settings** → **About phone** → tap **Build number** 7 times).
2. Go to **Settings** → **System** → **Developer options** → **Wireless debugging**.
3. Tap **Pair device with pairing code** to get the **pairing IP:port** and **6-digit code**.
4. In PowerShell, run:
   ```powershell
   adb pair <IP>:<PAIRING_PORT>
   ```
5. Enter the 6-digit pairing code when prompted.
6. Return to the main **Wireless debugging** screen and follow **Step 2 (Connect)** above using the main screen's port (not the pairing port).

---

## Useful Commands

| Action | Command |
| :--- | :--- |
| Check connected devices | `adb devices` |
| Build & install debug APK | `.\gradlew.bat installDebug` |
| Build debug APK without installing | `.\gradlew.bat assembleDebug` |
| Run unit tests | `.\gradlew.bat testDebugUnitTest` |
| View live logs for ChargeWatt | `adb logcat --pid=$(adb shell pidof -s com.aipos.chargewatt)` |
| Uninstall ChargeWatt from phone | `adb uninstall com.aipos.chargewatt` |
| Disconnect wireless device | `adb disconnect` |
| Restart ADB server | `adb kill-server; adb start-server` |

---

## Troubleshooting

- **`adb` is not recognized:** Open a new terminal window so it picks up the Android SDK platform-tools `PATH` (e.g., `%LOCALAPPDATA%\Android\Sdk\platform-tools` on Windows or `~/Android/Sdk/platform-tools` on macOS/Linux).
- **Connection refused / failed to connect:** Check that **Wireless debugging** is still ON, both devices are on the same Wi-Fi network, and you used the **current port** from the main Wireless debugging screen (not the pairing port).
- **Device shows as `offline`:** Run `adb disconnect`, check the current IP:port on the phone, and run `adb connect <IP>:<PORT>` again.
- **Install fails with signature mismatch:** Uninstall the existing app first (`adb uninstall com.aipos.chargewatt`), then run `.\gradlew.bat installDebug`.
