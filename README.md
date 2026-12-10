<p align="center">
  <img src="assets/NudgePlusIcon.png" alt="Nudge+ icon" width="128" height="128">
</p>

<h1 align="center">Nudge+</h1>

<p align="center">
  The Xposed edition of <a href="https://github.com/DarkAspect1/Nudge-Edge">Nudge</a>: custom colors, a Nudge-style back gesture, a status-bar brightness swipe, extra-button pops and a new settings UI.
</p>

<p align="center">
  <a href="https://github.com/trstn-k/Nudge-Edge-xposed/releases/latest">
    <img src="https://img.shields.io/github/v/release/trstn-k/Nudge-Edge-xposed?style=flat&logo=github&logoColor=white&label=Release&labelColor=1f1f2e&color=00b894" alt="Latest release">
  </a>
  <a href="https://github.com/trstn-k/Nudge-Edge-xposed/releases/latest">
    <img src="https://img.shields.io/github/downloads/trstn-k/Nudge-Edge-xposed/total?style=flat&logo=github&logoColor=white&label=Downloads&labelColor=1f1f2e&color=6c5ce7" alt="Total downloads">
  </a>
  <img src="https://img.shields.io/badge/Xposed-libxposed%20API%20101%2B-e17055?style=flat&labelColor=1f1f2e" alt="Xposed module">
</p>

<p align="center">
  <a href="https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/trstn-k/Nudge-Edge-xposed">
    <img src="assets/ObtainiumBadge.png" alt="Get it on Obtainium" height="56">
  </a>
</p>

> [!WARNING]
> **Nudge+ is an unofficial personal fork** of **[Nudge by DarkAspect1](https://github.com/DarkAspect1/Nudge-Edge)**. All credit for the original app goes to them, so please support the original project!
>
> - **Written by AI:** all changes in this fork were written by Claude (Anthropic's AI, via Claude Code) for my personal use. I did not write or review the code myself.
> - **Tested on one phone only:** my OnePlus 15 running Resurrection Remix, rooted with KernelSU Next + Vector. It may not work on other devices or ROMs.
> - **No warranty:** use it at your own risk; I'm not responsible if anything breaks. The back gesture and the brightness swipe hook into System UI (see [Recovery](#recovery)).
> - **Why it's public:** I hope DarkAspect1 finds some of these ideas useful for the main app, and anyone is welcome to reuse the code (GPL-3.0, like the original).

## What's different in Nudge+

- **New settings UI:** Features · Appearance · Settings, like the Android Settings app. Every feature has its own page; hidden settings (fluidity, blur, icon sizes, mixer sizes) are in "Advanced" sections.
- **Custom colors** (Appearance) for the volume slider, the audio mixer and the edge pops: simple (one base and one accent color, with readable track and icon colors worked out for you) or advanced (every color separately). Dark and Light Mode each keep their own palette, and **Follow System Theme** switches between them.
- **Nudge-style back gesture** (Xposed): replaces System UI's floating back arrow with an edge pop in the same shape and colors as Nudge's pops. Depth, height, chevron and glow are adjustable.
- **Status-bar brightness swipe** (Xposed): swipe sideways along the status bar to change brightness, shown as a Nudge pop; swiping down still opens the shade. Sensitivity, take-over, dead zones and position are adjustable.
- **Extra button pop:** an edge pop for an extra hardware button (made for the OnePlus 15 Plus Key) that shows what the press did, with an icon per press type (optionally separate on/off icons) from a searchable icon picker.
- **Root as an alternative to Shizuku:** everything that uses Shizuku also works with root. Root is only asked for when you use it.
- **Xposed module page** (Settings): module status per feature, one-tap permission grant, a **debug log** with a copy button, and a System UI restart button.

## Requirements

| Feature | No root | Shizuku or root | Root + Vector (Xposed) |
|---|:---:|:---:|:---:|
| Edge pops, volume slider, audio mixer, DND/Silent and Actions panels, persistent nudges, custom colors | ✅ | | |
| Per-app volume, cloaked apps, DND via Shizuku/root, extra button on ROMs that hide the key | | ✅ | |
| Back gesture pop, status-bar brightness swipe | | | ✅ |

For the Xposed features: Zygisk (tested: KernelSU Next + NeoZygisk/ReZygisk), [Vector](https://github.com/JingMatrix/Vector) or another framework with the modern libxposed API 101+ (only tested with Vector), module scope **System UI**, gesture navigation for the back gesture, and `WRITE_SECURE_SETTINGS` for Nudge+ (one tap in Settings → Permissions via Shizuku or root, or `adb shell pm grant com.nudge.edge android.permission.WRITE_SECURE_SETTINGS`).

## Install

1. **Uninstall the original Nudge first.** Nudge+ uses the same package name but is signed with a different key, so it can't update over it (your Nudge settings are reset).
2. Download the APK from [Releases](https://github.com/trstn-k/Nudge-Edge-xposed/releases) (or use Obtainium) and install it.
3. Open Nudge+ and enable its accessibility service (Shizuku or root can do this for you).
4. *Optional, for the Xposed features:* enable the Nudge+ module in Vector with **System UI** as scope, then reboot. In Nudge+, grant the permission in Settings → Xposed module, then turn on **Back Gesture** or **Brightness Swipe** in the Features tab.

## Recovery

If System UI ever crash-loops after enabling the module:

- reboot into your root manager's **safe mode** (KernelSU: turns off all modules), or
- **disable the Nudge+ module in Vector** and reboot, or
- with adb or a root shell: `settings put global nudge_back_cfg 0` switches the back gesture and brightness swipe off.

## Credits

- **[Nudge](https://github.com/DarkAspect1/Nudge-Edge)** by DarkAspect1: the original app. Nudge+ keeps its license, **GPL-3.0** (see [LICENSE](LICENSE)); you're welcome to reuse any of the fork's code under it.
- **[EdgeBackCustomizer](https://github.com/cq61tech/EdgeBackCustomizer)** by cq61tech (MIT): the back-gesture hook follows its approach (hooking `BackPanel.onDraw` / `BackPanelController.onMotionEvent` and passing settings through `Settings.Global`). No code was copied from it.
- **[libxposed API](https://github.com/libxposed/api)**, compile-only dependency of the Xposed module; **[libsu](https://github.com/topjohnwu/libsu)** for root access.

<br>

---

*Original README below.*

---

<p align="center">
  <img src="assets/NudgeIcon.png" alt="Nudge Edge icon" width="128" height="128">
</p>

<h1 align="center">Nudge</h1>

<p align="center">
  A highly customizable app that shows edge pops/animations, a redesigned volume slider, actions & modes panels and edge handles.<br>
  Based on a concept design that has now become a reality.
</p>

<p align="center">
  <a href="https://github.com/trstn-k/Nudge-Edge-xposed/releases/latest">
    <img src="https://img.shields.io/github/v/release/trstn-k/Nudge-Edge-xposed?style=flat&logo=github&logoColor=white&label=Release&labelColor=1f1f2e&color=00b894" alt="Latest release">
  </a>
  <a href="https://github.com/trstn-k/Nudge-Edge-xposed/releases/latest">
    <img src="https://img.shields.io/github/downloads/trstn-k/Nudge-Edge-xposed/total?style=flat&logo=github&logoColor=white&label=Downloads&labelColor=1f1f2e&color=6c5ce7" alt="Total downloads">
  </a>
  <a href="https://github.com/DarkAspect1/Nudge-Edge/stargazers">
    <img src="https://img.shields.io/github/stars/DarkAspect1/Nudge-Edge?style=flat&logo=github&logoColor=white&label=Stars&labelColor=1f1f2e&color=fdcb6e" alt="Stars">
  </a>
  <img src="https://img.shields.io/badge/Android-8.0%2B-3DDC84?style=flat&logo=android&logoColor=white&labelColor=1f1f2e" alt="Android 8.0+">
  <img src="https://img.shields.io/badge/Shizuku-supported-0984e3?style=flat&labelColor=1f1f2e" alt="Shizuku supported">
</p>

<p align="center">
  <a href="https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/trstn-k/Nudge-Edge-xposed">
    <img src="assets/ObtainiumBadge.png" alt="Get it on Obtainium" height="56">
  </a>
</p>

<p align="center">
  <img src="assets/nudge_volume.png" width="23%" alt="Volume slider">
  <img src="assets/nudge_edge_pops.png" width="23%" alt="Rounded edge pops">
  <img src="assets/nudge_edge_pops_flat.png" width="23%" alt="Flat edge pops">
  <img src="assets/nudge_modes.png" width="23%" alt="Modes panel">
</p>

<p align="center">
  <img src="assets/nudge_silent.png" width="23%" alt="Sound / Silent panel">
  <img src="assets/nudge_dnd.png" width="23%" alt="DND panel">
  <img src="assets/nudge_apps.png" width="23%" alt="Open apps menu">
  <img src="assets/nudge_menu.png" width="23%" alt="Edge handle actions">
</p>

## Features

- **Edge pops:** on volume and power button presses.
**Choose between two options:** Rounded-top or Flat-top with an optional white glow
  
- **Custom volume slider:** a slider connected to the bezels that feels integrated with the phone.
- **Optional Thin volume slider:** when long pressing volume up/down or clicking them +2 times, it shows a thin slider
- **Cycle between Ring, Vibrate, and Mute modes easily:** Long pressing the sound icon on the slider HUD cycles between these 3 modes and displays a label for the current mode
- **Transparency & Blur for volume slider**
- **Audio Mixer:** attach it to the volume slider or leave it floating.

  ---
- **DND/Silent panel:** Three modes sound/vibrate/silent panel & dnd on/off panel.
- **Modes/Actions panel:** add new custom modes with custom icons/colors/names or even edit the existing ones and change their order like how you want it to be! **How it works:** it sends a quick silent notification that can be used by different automation/routine apps to do the functionality you want. or even better, for automation apps specifically that can receive broadcasts, the app sends a broadcast when a mode is selected alongside the silent notification (there's a guide in the app for detailed info)
- **Both panels are triggered using side buttons** with up to 7 different combinations (custom buttons included for devices that has an additional button). When the panels are open, you can switch between modes using volume buttons or gesture swiping!

   ---
- **Nudge Edge handles:** open by swiping: Run actions like screenshots, flashlight, camera, and more.
**Up to 10 nudges.**
  
- **Featured Actions:**
- **Nudge Menu:** a customizable menu that has all nudge actions in a single place by cycling between them
- **Open Apps Menu:** choose your favourite apps, re-order them as you like, and cycle between them

   ---
- **Individual app volume:** every app that has a sound shows a slider with the app name and icon **Must note that it uses Shizuku**
- **Volume Counter:** Show volume count on your volume slider, applies to individual app volume slider too.

   ---
- **Shizuku Implementation:**
  
- **Grant all permissions with a single click**

- **Manage cloaked apps to hide the app accessibility (eg. banking apps)**

- **Watchdog to keep the app & accessibility service alive**

- **Watchdog to keep permissions active**

- **Use shizuku for DND**

- **Use shizuku for hold power button**

  ---
- **All panels activity:** all panels are accessible from activity launcher or any similar feature in different apps.
- **Tapping anywhere on the screen dismisses the panels**
- **Want haptics too? there's a whole section for that part:** every panel has a separate switch
  
   ---
## Problems and how to fix them

### Play protect flagged the app?

- **Method 1: Pause Play Protect:** Open Google Play Store, tap your Profile Icon (top right), Choose Play Protect, tab the Settings icon (top right) and Toggle OFF "Scan apps with Play Protect" and tap Pause. Install Nudge apk.
- **Method 2: Install Using Obtainium:** Click the badge on top to add the repo and install the app
- **Method 3: ADB/Shizuku:** run "adb install nudge-online.apk" OR "adb install nudge-offline.apk" or using 3rd-party installers like InstallerX Revived.

### Accessibility denied?

- **Method 1: Manually:** Users on Android 13+ after installing, go to Settings, Apps, Nudge, 3 dots menu on top right corner (⋮), Allow restricted settings so the accessibility toggle isn't grayed out for the app. now go back to accessibility page and enable it.
- **Method 2: Automatically via Shizuku in-app**

### Banking app shows a warning about Nudge?

- **WHY it happens:** Because the app is installed from outside the playstore and has accessibility permission, and since banking apps has a hardened system of checking the device for potential security threats, it will see that the app might be dangerous and shows a warning or refuses to open. (yes, accessibility service might be dangerous if its **misused** because it allows the app that has the accessibility permission to control the screen. **However, my app only needs it to display overlays like edge pop, volume slider, dnd and actions panels**)
- **How to bypass the warning: Requires Shizuku:** Grant shizuku permission in settings tab, manage cloaked apps, select your banking app and hit done.

    ---
## Two variants of the app
- Online variant has internet permission, shows app updates and checks for them in selected periods or manually, and provides in-app updates.
- Offline variant doesnt show updates at all and doesnt have internet permission
