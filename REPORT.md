# SafeGuard: Build Report

## v1.3 changes

**Custom unlock delay, up to 30 days:**
- Settings > Unlock delay: presets Off / 30 min / 1 h / 1 day / 7 days, or a custom value in minutes, hours or days (max 30 days).
- Delays of 1 day or more ask for confirmation first.
- The wait now **survives reboots**: time is counted on the monotonic clock and added up across restarts. Time while the phone is off is not counted. Changing the date or time does not skip it.
- Confirm window: 10 minutes for delays up to 1 hour, 24 hours for longer delays.
- Shortening the delay still needs the full current wait. With 7 days set, going back to 30 minutes takes 7 days.
- Removing custom blocked domains or keywords, and removing Device Owner, now need "Unlock 5 min" first, so they also go through the delay.

## v1.2 changes

**Unlock delay (cooling-off period):**
- Settings > Unlock delay: Off, 5, 15, 30 (default) or 60 minutes.
- Delayed actions: Stop protection, Unlock 5 min, and Turn off uninstall protection. Tap the action, wait for the timer, then confirm with the PIN within 10 minutes, or the request expires.
- A longer delay applies at once. A shorter delay must itself wait out the current delay, so the delay cannot be skipped by lowering it.
- The timer uses the monotonic clock: changing the date or time does not skip it. Restarting the phone cancels the request.
- Strict mode still blocks all of these actions completely.

**Uninstall protection:**
- Home card and Settings section with **Turn on**. Turn on opens the Android device admin screen: accept it, and Android will not let anyone uninstall SafeGuard.
- Turn off is in SafeGuard Settings, behind the PIN and the unlock delay. It is not possible during strict mode, or while SafeGuard is Device Owner.

**Fixes:**
- Closed a bypass: tapping a Setup checklist button used to unlock **all** protected screens for 2 minutes. Now only the VPN settings page is allowed, only for Always-on setup, and never App info, uninstall or deactivate screens. The battery and accessibility buttons give no unlock.
- The Android "Activate device admin" screen is always allowed, so uninstall protection can be turned on at any time.
- Starting strict mode now also requires Always-on VPN (or Device Owner).

## v1.1 changes

**Strict mode** (Settings > Strict mode, needs PIN to reach Settings):
- Pick 1–365 days, confirm. Until it ends, nobody can stop protection, use the temporary unlock, or remove custom domains/keywords, even with the PIN. There is no override and no recovery code.
- The countdown uses the phone's monotonic clock and boot count. Changing the date or time does not shorten it. Time while the phone is switched off is not counted, so strict mode lasts longer if the phone is off.
- The accessibility layer also blocks these screens during strict mode: USB/wireless debugging, the Private DNS hostname dialog, factory reset screens, and other apps' VPN consent dialogs.
- Starting strict mode requires the VPN and the Accessibility service to be on.

**Device Owner support (optional)**, set once over ADB:
- Always: SafeGuard is forced as Always-on VPN with lockdown.
- During strict mode: uninstall blocked (`setUninstallBlocked`), plus `DISALLOW_FACTORY_RESET`, `DISALLOW_SAFE_BOOT`, `DISALLOW_DEBUGGING_FEATURES`, `DISALLOW_CONFIG_VPN`, `DISALLOW_CONFIG_PRIVATE_DNS`, `DISALLOW_ADD_USER` and `DISALLOW_USB_FILE_TRANSFER`. These are cleared automatically when strict mode ends.
- Settings > "Remove Device Owner" is available only when strict mode is off.

**How to make SafeGuard Device Owner** (one time, needs a computer):
1. On the phone, remove all accounts (Google, Samsung, etc.). Android refuses Device Owner while any account exists.
2. Settings > About phone > tap Build number 7 times. Then Developer options > USB debugging on.
3. Install SafeGuard and set the PIN.
4. Install Android platform-tools on the computer, connect USB, accept the prompt on the phone, and run:
   `adb shell dpm set-device-owner com.safeguard.app/.admin.AdminReceiver`
   On success it prints "Success: Device owner set to package…".
5. Add the accounts back. Turn USB debugging off. Finish the Setup checklist, then start strict mode.

**What still gets around it (v1.1):**
- Without Device Owner: safe mode, factory reset and ADB still work (Section 4 below).
- With Device Owner + strict mode: the Settings reset and safe-mode reboot are blocked. A **factory reset from the recovery menu** (hardware keys while powered off) still wipes the phone. No app can block that. After that reset, the Google account lock (FRP) asks for the phone owner's Google account.
- If the phone owner's Google account is used for Find My Device "Erase", that also wipes the phone.


**APK:** `D:\Zuman\Android app\SafeGuard\app\build\outputs\apk\debug\app-debug.apk` (about 16 MB, debug-signed)

Build (v1.0): `./gradlew assembleDebug` finished with **BUILD SUCCESSFUL**, 0 errors, 0 Kotlin warnings.
Toolchain: JDK 17 (Temurin), Android SDK platform 34 and build-tools 34.0.0, Gradle 8.7, AGP 8.5.2, Kotlin 1.9.24. The toolchain is in `D:\Zuman\Android app\.toolchain`, with a junction at `C:\sgtc`. The junction exists because the Android SDK tools fail on paths that contain spaces.

The APK was built but **not tested on a real phone or emulator.** Test it on the phone before you rely on it.

## 1. Features

| Feature | Status | Notes |
|---|---|---|
| Local VPN, DNS only (fake DNS 10.0.0.1, no full tunnel) | Done | The VPN routes only 10.0.0.1 and some public DNS IPs. Other traffic does not go through the VPN. |
| Forward to CleanBrowsing Family 185.228.168.168, fallback 185.228.169.168 | Done | UDP, 3 s timeout per server, SERVFAIL if both servers fail |
| StevenBlack porn blocklist in assets, HashSet, subdomain match | Done | 76,815 domains (`alternates/porn-only/hosts`) |
| Blocked domain answers 0.0.0.0 (and `::` for AAAA) | Done | |
| Block DoH / DNS-bypass domains | Done | About 35 hosts. The Firefox canary `use-application-dns.net` returns NXDOMAIN, so Firefox turns off its own DoH. |
| Extra: trap public DNS IPs (8.8.8.8, 1.1.1.1, 9.9.9.9, OpenDNS, AdGuard, NextDNS…) | Done | DNS sent to these IPs is filtered. DoH/DoT to these IPs is dropped. |
| Forced SafeSearch (Google all ccTLDs, YouTube Restricted, Bing strict, DuckDuckGo safe) | Done | Returns A records of the SafeSearch host. AAAA returns empty, so apps use IPv4. |
| Foreground service + persistent notification | Done | `specialUse` foreground service type (needed for Android 14) |
| BOOT_COMPLETED receiver | Done | Also handles MY_PACKAGE_REPLACED |
| Restart if killed | Done (best effort) | START_STICKY. Alarm restart from onDestroy. Accessibility watchdog checks every 60 s. **Always-on VPN is the real guarantee.** |
| In-app guide: Always-on + Block connections, battery optimization button | Done | Setup tab |
| Accessibility: URL bar check in Chrome, Firefox, Samsung Internet, Opera, Edge, Brave | Done | Also Chrome Beta, Firefox Focus/Beta, Opera Mini. Checks blocklist domain + keywords on URL and title. Then BACK + HOME + toast. |
| Accessibility: protect App info / uninstall / VPN / Accessibility / device-admin screens | Done | On a Settings or installer screen that shows "SafeGuard" and a risky word (uninstall, force stop, deactivate, disconnect, forget, always-on…), the service presses BACK. It does not do this while the PIN unlock is active. |
| Device Admin | Done | Admin with no policies. Android does not allow uninstall while admin is active. |
| 6-digit PIN, SHA-256 + 16-byte salt, EncryptedSharedPreferences | Done | |
| PIN for settings, stop protection, 5-minute unlock | Done | |
| 5 wrong attempts gives a 30-minute lockout | Done | |
| Compose UI: Home (shield + blocked today), Setup checklist, Settings | Done | |
| Settings: custom domains, custom keywords, change PIN, temporary unlock | Done | |
| Errors handled with Log tags (`SG.Vpn`, `SG.Access`, …) | Done | |
| No data leaves the phone except DNS to CleanBrowsing | Done | No analytics, no backend. Debug log has blocked domain names, only on the device. |

## 2. File structure

```
SafeGuard/
├─ build.gradle.kts, settings.gradle.kts, gradle.properties, gradlew(.bat), gradle/wrapper/
├─ REPORT.md
└─ app/
   ├─ build.gradle.kts
   └─ src/main/
      ├─ AndroidManifest.xml
      ├─ assets/blocklist.txt        (76,815 domains)
      ├─ assets/keywords.txt
      ├─ res/xml/accessibility_config.xml, device_admin.xml
      ├─ res/drawable/ic_shield.xml, res/values/strings.xml
      └─ java/com/safeguard/app/
         ├─ SafeGuardApp.kt
         ├─ vpn/          DnsVpnService.kt, DnsPacket.kt, Blocklist.kt, Stats.kt, VpnController.kt, BootReceiver.kt (+ RestartReceiver)
         ├─ accessibility/ GuardAccessibilityService.kt
         ├─ admin/        AdminReceiver.kt
         ├─ security/     PinManager.kt, SecureStore.kt
         └─ ui/           MainActivity.kt, Screens.kt, SystemStatus.kt, Theme.kt
```

## 3. Features not completed

None. Some features work as well as Android allows ("best effort"). Section 4 explains the limits.

## 4. Known limitations and ways to get around the block

No app without root or Device Owner can be 100% tamper-proof. Ways around SafeGuard:

1. **Safe mode.** In safe mode, third-party apps (VPN, accessibility, admin) do not run. The user can uninstall from there after deactivating admin. Only a Device Owner app can block safe mode. Device Owner needs a factory reset or ADB provisioning.
2. **Factory reset.** It removes everything. Not preventable.
3. **ADB.** With USB debugging, `adb uninstall` works after the user deactivates admin with adb. Keep Developer options off.
4. **Another VPN app.** It replaces SafeGuard (`onRevoke`). "Always-on + Block connections without VPN" helps. Settings stays reachable, but the accessibility layer blocks screens that mention SafeGuard. A new VPN app's consent dialog does not mention SafeGuard and is not blocked.
5. **Private DNS (DoT).** A custom Private DNS host, for example `dns.adguard.com`, can go around the VPN DNS. Its hostname is in the blocklist, and well-known DoT IPs are routed into the tunnel and dropped. Unknown or self-hosted servers still work around it.
6. **DoH/VPN apps and proxies with hard-coded unknown IPs**, Tor/Orbot, and in-app browsers that use their own resolvers.
7. **IPv6-only DNS.** The VPN sets only an IPv4 DNS server. In practice Android sends all lookups to it, but this was not tested on every OEM.
8. **Cached DNS.** Sites that were already resolved before the VPN started can keep working until the DNS cache expires (minutes).
9. **Accessibility layer:**
   - Browsers not on the list, or new browser versions that rename URL-bar view IDs, are not checked by the URL layer. The DNS filter still works for them.
   - Settings screens that use other wording or another language may not match the risky words. The words list is English only.
   - Android 13+ marks side-loaded apps as "restricted settings". The user must allow it in App info before turning on accessibility.
   - OEM "app lock" or battery killers (Xiaomi, Huawei, Oppo) can stop the service.
10. **Setup-window gap.** Tapping a checklist button for an **unfinished** step gives a 2-minute unlock window, so that the step can be done. During that window, protected screens are reachable.
11. **Keyword false positives.** Keywords such as "xxx" or "milf" can appear in innocent URLs. Edit `assets/keywords.txt` or remove custom keywords in Settings.
12. **Images in search and social apps.** Content on non-blocked domains (Reddit, X, Telegram, Instagram) is not filtered. SafeSearch only covers Google, YouTube, Bing and DuckDuckGo.
13. **Restart limits.** Android 12+ restricts background foreground-service starts. The alarm and watchdog restart can fail silently. Always-on VPN is the dependable restart.
14. **Debug APK.** It is signed with a debug key. Before giving it to others, build a release APK signed with your own key.

## 5. Install and set up the phone

1. Copy `app-debug.apk` to the phone (USB, Drive, etc.).
2. On the phone, open the file. Allow "Install unknown apps" for the file manager or browser when Android asks. Tap **Install**. If Play Protect warns, tap **More details > Install anyway**.
3. Open **SafeGuard**. Allow notifications. Create a **6-digit PIN**. Keep the PIN private from the phone's user if the phone's user agreed to an accountability setup.
4. **Home > Turn on protection.** Accept the VPN connection request.
5. Open the **Setup** tab and complete each item:
   1. **Always-on VPN.** Tap "Open VPN settings", then the gear next to SafeGuard. Turn on **Always-on VPN** and **Block connections without VPN**.
   2. **Accessibility.** On Android 13+, first go to Settings > Apps > SafeGuard > ⋮ (top right) > **Allow restricted settings**. Then tap "Open Accessibility" > Installed apps > SafeGuard > On > Allow.
   3. **Device admin.** Tap "Activate", then **Activate this device admin app**.
   4. **Battery.** Tap "Allow" and confirm. On Samsung, also set Apps > SafeGuard > Battery > **Unrestricted**.
6. Recommended: Settings > Network > **Private DNS = Off/Automatic**. In Chrome: Settings > Privacy and security > **Use secure DNS = Off**. Turn off Developer options.
7. Test: open a blocked adult site. The page should fail to load, or the browser should go back and show "Blocked by SafeGuard". Google search should be SafeSearch-locked.

**To uninstall later:** SafeGuard > Settings (PIN) > **Unlock 5 min**. Then Settings > Security > Device admin apps > SafeGuard > Deactivate. Then uninstall normally.

## 6. Permissions

| Permission | Why |
|---|---|
| `INTERNET` | Send DNS queries to CleanBrowsing |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE` | Keep the VPN running with a notification |
| `RECEIVE_BOOT_COMPLETED` | Start after reboot |
| `POST_NOTIFICATIONS` | Show the persistent notification (Android 13+) |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | Battery optimization exemption button |
| `BIND_VPN_SERVICE` (VPN consent dialog) | Local DNS filter |
| `BIND_ACCESSIBILITY_SERVICE` (user enables it) | URL-bar check + settings protection |
| `BIND_DEVICE_ADMIN` (user activates it) | Block uninstall |

## 7. Build errors and warnings left

- Errors: **none**.
- Kotlin warnings: **none**. One unnecessary-safe-call warning was fixed.
- Note, not a build warning: `androidx.security:security-crypto 1.1.0-alpha06` is an alpha library, and Google has deprecated it. It works, but a future version could replace it with direct Android Keystore code.

## v1.4 changes — calling fix

- **Fixed:** WhatsApp (and other calling apps) stuck on "Connecting..." while the VPN was active.
- Calling apps are now excluded from the DNS tunnel: WhatsApp, WhatsApp Business, Messenger, Messenger Lite, Skype, Viber, imo, Google Meet/Duo, Google Phone, Zoom, Teams, LINE, Discord.
- The VPN now reports the real underlying network (Wi-Fi or mobile data) to Android, is marked as not metered, and uses MTU 1500, so apps see correct network state.
- Trade-off: those calling apps resolve DNS without the SafeGuard filter. Browsers and all other apps stay filtered.
