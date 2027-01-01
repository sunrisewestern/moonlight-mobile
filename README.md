# Thumblight

**English** | [简体中文](README.zh-CN.md)

An Android streaming client that turns the gamepad controls of PC games into touch controls like those of a mobile game. It is designed mainly for the gamepad mode of Path of Exile 2 (POE2).

It is based on [Artemis](https://github.com/ClassicOldSong/moonlight-android) 20.2.6, an enhanced fork of Moonlight Android, with some fixes from the official [Moonlight](https://github.com/moonlight-stream/moonlight-android). Streaming works the same way as in these apps, with [Sunshine](https://github.com/LizardByte/Sunshine) or [Apollo](https://github.com/ClassicOldSong/Apollo) on the PC.

![POE2 layout with icons and labels](docs/images/en/combat.png)

*The background is not a picture of the game, and the icons are the ones built into the app.*

## Features

- **Every button is independent**: position, size, shape, color, opacity, icon, label and mapping are set for each one. The D-pad is four separate buttons that can go anywhere.
- **Any mapping**: all gamepad buttons (including back buttons, touchpad and stick directions), keyboard, mouse, wheel, and combinations such as `LT+X`.
- **Saved by game and character**: a game can have several characters with a layout each, which you can sort by dragging. A stream opens the layout that was last used for the game, and you can switch while playing. A game is recognized under its English and its Chinese name.
- **POE2 skill icons**: search skills by their English or Chinese name and use them as button icons. You can also cut icons out of the game's picture, import pictures and ZIP icon packs, or let an AI model draw them.
- **Mobile game controls**: the movement stick appears where your finger lands. Hold a skill and drag to aim it (right stick). How each skill reacts can be chosen separately.
- **Combat page and menu page**: in combat, touches between the buttons are ignored. On the menu page, tapping the picture is a mouse click, which is handy for the inventory and the passive tree.
- **A clear view**: hold a button with the function **Hide buttons while held**, and all controls are invisible until you let go. They go on working, so you can keep moving meanwhile. To get this button, tap **Add → App functions** in the layout editor.
- **The phone as a gamepad**: play on a big screen and use the phone only for the controls, see [below](#using-the-phone-as-a-gamepad).
- **Visual editor**: drag and pinch right on the stream, with multiple selection, alignment, undo and redo. While you change the opacity, the panel gets out of the way and the buttons look exactly as in the game. Without a stream, you can also hold the phone upright, with the landscape layout above its options. A button turns the screen.
- **AI assistant**: tell it your skills and keys, and it builds the buttons, the icons and the whole layout. It also changes existing layouts and answers questions about the settings or changes them. You see a preview and decide whether to apply it.
- **Settings sorted by topic, with a search** that knows English, Chinese and everyday terms.
- **Backup** to a file or WebDAV, also automatically. Layouts can be exported and imported separately, including their pictures.

| Editing a layout | Choosing an icon |
| --- | --- |
| ![Editing a layout](docs/images/en/editor.png) | ![Choosing an icon](docs/images/en/icons.png) |

| Editing upright | Settings | AI assistant |
| --- | --- | --- |
| <img src="docs/images/en/editor_upright.png" width="270" alt="Editing upright"> | <img src="docs/images/en/settings.png" width="270" alt="Settings"> | <img src="docs/images/en/assistant.png" width="270" alt="AI assistant"> |

## Installation

Download the `arm64-v8a` APK of the [latest release](https://github.com/sunrisewestern/thumblight/releases/latest). This is the right one for all phones of recent years. For a TV, see [below](#on-a-tv). The app needs Android 5.0 or later, and Android 7.0 to cut icons out of the picture.

It has its own application ID, so it can be installed next to Moonlight and Artemis. Up to version 1.0.0 it was called Moonlight Mobile. Newer versions install over it and keep the settings and layouts, and the backups are still named `MoonlightMobile`.

Builds from before the release of 1.0.0 were signed with another key, and Android does not install the release over them. Save a [backup](#backup) to a file or WebDAV first, uninstall the old app, install the release and restore the backup. The PC has to be paired again.

### On a TV

The app also runs on the Chromecast with Google TV and on other devices with Android TV. There it shows the game, and you play with a real gamepad or [with the phone](#using-the-phone-as-a-gamepad).

The Chromecast with Google TV needs the `armeabi-v7a` APK, although its processor would be able to run the other one. On other TVs, use this one if Android refuses `arm64-v8a`. To install it from a computer with [adb](https://developer.android.com/tools/adb):

1. On the TV, open **Settings → System → About** and press OK on **Android TV OS build** seven times. This shows the developer options.
2. Turn on **Wireless debugging** under **System → Developer options**, and choose **Pair device with pairing code** there.
3. On the computer, in the same network, enter the address and the code that belong to the pairing. Then connect to the address on the page before, which has another port:

```sh
adb pair <address>:<pairing port>
adb connect <address>:<port>
adb -s <address>:<port> install -r Thumblight-<version>-armeabi-v7a.apk
```

On the PC, Apollo gives all permissions only to the first device that was paired. If the TV shows error 403 when a game starts, open the **PIN** page of Apollo and allow the TV to launch apps, and also gamepad, mouse and keyboard input.

What is different on a TV:

- A new installation streams with 1080p, 60 FPS and 20 Mbps instead of 720p.
- Hold OK on a PC or a game for more options. During a stream, Back on the remote control opens the menu. Its arrow keys and OK are the arrow keys and Enter of a keyboard on the PC, not a gamepad.
- To unlock Windows with the remote control, open the menu and choose **Unlock the PC**. It clicks on the lock screen, so that the password field appears, and shows a keyboard. Type the password and press the arrow key **→** of the keyboard, which is Enter. For other text, choose **Show soft keyboard**. Back closes the keyboard.
- Touch controls and all settings for them are hidden, because there is no touchscreen.
- Many TVs have no app for choosing files. Use WebDAV for [backups](#backup) then.

## POE2 quick start

1. Install Sunshine or Apollo on the PC, pair it, and add POE2 to its apps. The POE2 layout is used automatically if the name of the app contains “Path of Exile 2”, “POE2” or “流放之路2”. For any other name, long-press the app in the list and choose **Touch layout…**.
2. Before streaming, open **Settings → Touch buttons → Touch layouts** and tap **Import POE2 skill icons**.
3. Start the stream. The game switches to gamepad mode when it detects the gamepad.
4. Tap the cog at the top left to open the layout panel, then **Edit layout**. Tap a button to change its icon or mapping, or drag it.
5. Tap **New character** for another character. It starts as a copy of the current layout, and the two are independent from then on. You can also choose **Let the AI build it from my skills and keys**, see [AI assistant](#ai-assistant).

### Default POE2 keys

| Button | Function |
| --- | --- |
| Left side | Move (left stick) |
| RB | Basic attack |
| A, X, Y, RT | First set of skills |
| LT + A, X, Y, RB, RT | Second set of skills |
| B | Dodge roll |
| ← / → | Life flask / mana flask |
| ↓ | Map |
| Menu / View | Menu and inventory / show and change the key bindings |

These come from community sources and have not been checked one by one in version 1.0 of the game. If yours are different, change the mapping in the editor or the key binding in the game.

### Aiming skills by dragging

Hold a skill and drag, and the app pushes the right stick in that direction. When the skill is used depends on the **Reaction** of the button:

| Reaction | Effect |
| --- | --- |
| On drag (default for skills and the basic attack) | Nothing happens while you drag. The skill is used in the chosen direction once the finger rests or lifts. It stays held as long as the finger is down, and you can keep turning. A tap, or holding still for 0.5 seconds, uses it without a direction |
| On release | Dragging only aims, and lifting the finger uses the skill once |
| Hold | The skill is used on touch, and dragging only changes the direction afterwards |
| Toggle | Tap to keep it held, tap again to let go |

**Use without dragging after** can be set for each button, also to wait until the finger lifts. For skills without a direction, set **Dragging the finger** to **Nothing**, and they are used right on touch. You can also add a separate right stick in the editor.

### Game rules

Each touch results in one press of its button or combination, like on a real gamepad. The app has no rapid fire, macros or automatic skills.

### Skill icons

The names and icons of the skills belong to Grinding Gear Games and are **not part of this repository or the APK**. When you import them, or let the AI assistant set skills, the app downloads them to your phone from public data that the community has extracted ([RePoE](https://github.com/repoe-fork/repoe), [poe-art](https://github.com/pobredux/poe-art), [poe2brain](https://github.com/lifan-builds/poe2brain)), for personal use only.

Besides the English names, the search and the AI assistant know the traditional Chinese names, most names of the edition for mainland China, and common nicknames.

This project is not affiliated with Grinding Gear Games.

## Using the phone as a gamepad

A TV, tablet or another computer shows the game, and the phone only sends the input. It uses the same layouts, icons and aiming as a stream on the phone.

![The phone as a gamepad](docs/images/en/gamepad.png)

This needs [Apollo](https://github.com/ClassicOldSong/Apollo) or its fork [Vibepollo](https://github.com/Nonary/Vibepollo) on the PC. Sunshine does not have such a mode.

1. In the web page of Apollo, turn on **Configuration → Input → Enable Input Only Mode** and save. Then tap **Restart Apollo** under **Troubleshooting**, because Apollo only reads this setting when it starts. Skip this step with Vibepollo and leave the setting off: Vibepollo always offers this mode, and the setting only hides your other games while one is running.
2. Apollo only gives the first paired device all permissions. If this phone is not the first one, open the **PIN** page of Apollo and allow **Launch Apps**, **Controller Input**, **Mouse Input** and **Keyboard Input** for it.
3. Start the game on the big screen, with this app or any other Moonlight client. If it is this app on a device with a touchscreen, turn off the touch controls there. Switch off gamepads that are connected to it as well: many games only listen to the first gamepad.
4. On the phone, open the PC and tap **Use phone as gamepad**, or long-press the PC in the list and choose it there. If something is missing on the PC, the app lists what to change.

The phone finds out which game is running and opens its layout, also if you start another game later. If the game is not in the list of Apollo, for example because you started it from the desktop, choose the layout in the panel behind the cog.

On the combat page, touches between the buttons do nothing. The menu page is a touchpad: drag to move the mouse, tap to click, tap with two fingers for a right click, and drag with two fingers to scroll. Layouts without a button for this page have the choice in the panel behind the cog.

Leaving this mode only disconnects the phone. The game keeps running on the big screen.

While another device runs a game, Vibepollo lists it twice on the phone. The entry marked **Running** shows the picture of that game on the phone. You do not need it for the gamepad.

## AI assistant

1. Add an AI service in **Settings → AI assistant**: Claude, OpenAI, Gemini, DeepSeek, Qwen, Kimi, GLM and others. Enter your own API key and choose a model. Ollama or LM Studio on your own PC work as well, and so does any service that is compatible with the API of OpenAI or Anthropic.
2. Ask in the settings, in the layout editor (**AI** button) or during a stream (**AI assistant** in the layout panel), for example “My phone gets hot, I want to save power” or “Make the skill buttons larger”.
3. Its changes are listed one by one, with a preview for layouts. They take effect when you tap **Apply**, and can be undone. Settings, keys and skills that do not exist are skipped with a reason, and **Correct it** makes the AI try again.
4. You can leave the app or turn the screen off while the AI is answering. A notification shows that it is still working and can stop it, and another one tells you when the answer is there. Android asks for the permission to show them the first time. The conversation is kept until the app is closed for good, for example by Android when it needs memory.

### Buttons, icons and layouts by AI

Open **Settings → Touch buttons → Touch layouts → Build with AI** and write down your skills and keys:

> Boneshatter RT, Sunder LT, Leap Slam Y, Intimidate RB, basic attack X, life flask ←, mana flask →, town portal LB+↑, the rest as usual

| Goal | What you can say |
| --- | --- |
| Build a whole layout | The example above. The first skill gets the large button below the right thumb, and keys that you do not mention are added as in the game |
| Add a button | “Add a town portal button, LB+↑” |
| Set a skill | “Change Y to Leap Slam”. This sets the icon, the name and the reaction |
| Change places and sizes | “The buttons are too crowded, rearrange them”, “Make the skill buttons larger”. Buttons do not end up on top of each other |
| Make an icon | “Draw a red skull for this button”, or attach the picture of the game and say “Use the skill icons in the picture” |

Select a button in the editor first, and “this button” refers to it. The AI only says what each button is for, and the app chooses places, sizes and reactions, so smaller models can do it as well. Cutting icons out of the picture takes a model that can see pictures.

Only POE2 has built-in default functions. Other gamepad games get all the keys too, but only with the names of the keys. A layout does not change the key bindings of the game, so the two have to match.

### Drawing your own icons

- **In the chat**: ask for own icons, as in the last example above.
- **When choosing an icon**: tap a button in the layout editor, then **Choose icon → AI drawing**. Describe the icon, tap **Draw**, and use the result or draw again. The label of the button is the first suggestion.

By default, the model of the chat draws the icons from simple shapes. For real pictures, choose a model that generates them in **Settings → AI assistant → Drawing model**. It can belong to another service than the chat, for example Claude for the chat and OpenAI for the icons. Services that have such models include OpenAI, Gemini, SiliconFlow, OpenRouter, Qwen, GLM and xAI. Claude and DeepSeek have none.

The service usually charges for every picture. In the chat, icons are only painted if you ask for them, at most 12 per answer, and icons that stay the same are not painted again. If painting fails, you get simple shapes and the reason.

### Layout files from another AI

To create a layout file with an AI outside the app, give it [this guide](docs/touch-layout-for-ai.md) (in Chinese).

### Privacy and cost

Each question sends the question, the app's settings, the names of your games and layouts, the selected layout, information about the screen and the picture that you have attached to the service that you have chosen. A separate drawing model only gets the descriptions of the icons. The services may charge you for this. The API key is stored encrypted on the phone and is not part of the questions.

Signing in with a ChatGPT account uses the method of OpenAI's open source program Codex. OpenAI has not opened it to other apps, and it may stop working at any time. Whether to use it is up to you.

## Backup

**Settings → Backup** saves to a file or WebDAV (Nextcloud, Synology and others), and can also back up automatically to a folder or WebDAV. A backup contains all settings, touch layouts and pictures, profiles and AI services.

- With a password, the backup is encrypted and includes API keys and passwords. Without one, it does not contain them. A backup cannot be restored if its password is lost.
- On a new phone, the PC has to be paired again.
- The current configuration is saved before restoring, so that this can be undone.

## Building

You need JDK 17 or later, Android SDK 36 and NDK 27.0.12077973.

```sh
git clone --recursive https://github.com/sunrisewestern/thumblight
cd thumblight
./gradlew :app:assembleNonRoot_gameRelease      # APKs in app/build/outputs/apk/
./gradlew :app:testNonRoot_gameDebugUnitTest    # tests
```

The releases are signed with the same key as [RunAnalyzer](https://github.com/sunrisewestern/RunAnalyzer), which is not part of the repository. A build uses it if `HEALTHANALYZER_STORE_FILE`, `HEALTHANALYZER_STORE_PASSWORD`, `HEALTHANALYZER_KEY_ALIAS` and `HEALTHANALYZER_KEY_PASSWORD` are set in `~/.gradle/gradle.properties`. GitHub Actions takes the last three from secrets of the same name, and the key itself from the secret `RELEASE_KEYSTORE_BASE64`. To release a version, increase `versionName` and `versionCode` in `app/build.gradle`, then push a tag with the same version, such as `v1.2.0`. It is released when the tests pass, but only with this key. Pushes to `main` release nothing.

Without them, builds are signed with `app/signing/shared.keystore`. This key is public and only makes sure that versions built on different computers can be installed over each other. Use your own key if you publish the app.

The code of the touch layouts is in [`app/src/main/java/com/limelight/touchlayout`](app/src/main/java/com/limelight/touchlayout), the AI assistant in [`ai`](app/src/main/java/com/limelight/ai) and the backup in [`backup`](app/src/main/java/com/limelight/backup). The rest stays as close to Artemis as possible, which makes it easier to merge its updates.

## License and credits

This project is licensed under the [GPLv3](LICENSE.txt).

- [Moonlight](https://github.com/moonlight-stream/moonlight-android) and [Artemis](https://github.com/ClassicOldSong/moonlight-android): GPLv3
- Built-in icons from [Material Design Icons](https://pictogrammers.com/library/mdi/): Apache 2.0
- Table of simplified and traditional characters from [OpenCC](https://github.com/BYVoid/OpenCC): Apache 2.0
