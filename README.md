# Floating Clawd

A pixel Clawd that floats on your Windows desktop. Tap him and a glass to-do list for **today** opens beside him. The same list shows up in an Android home-screen widget, and changes sync both ways through Supabase.

![Floating Clawd: the glass panel open next to Clawd](docs/screenshot.png)

## What it does

- **Clawd floats above every window.** Drag him anywhere. Clicks on the empty space around him pass through to whatever is underneath.
- **Tap him** (or press `Ctrl` `Alt` `Space`) to open today's list. Press `Esc`, click outside, or tap him again to close it.
- **Today's list:** add tasks, tick or untick them, click a title to rename it, drag the grip to reorder, use the trash icon to delete.
  - Unfinished tasks from earlier days roll over with a `FROM MON` tag.
  - Finished tasks stay under **DONE** for the rest of the day.
- **Moods:** Clawd reacts to your list.
  - He hops when you tick something off and celebrates when everything is done.
  - He types while the list is open and has coffee in the morning.
  - He gets sleepy late at night, and shows a little raindrop when he's offline.
  - When nothing else is going on, every few minutes he fidgets: a wave, a hop, a look around, a wink, a stretch, a hummed tune or a little heart.
- **Resize him:** hold `Ctrl` and scroll over Clawd, or right-click the tray icon and pick **Size**. Sizes run from Small to Extra large; he stays anchored to his bottom-right corner.
- **Works offline.** Changes are saved locally and sync when you're back online. If the laptop and phone edit the same task, the latest edit wins.
- **Orca alerts:** when an agent in Orca finishes a task, Clawd waves and a speech bubble pops up over him with the workspace, the chat's title and the start of the agent's last reply.
  - Click the bubble to dismiss it; otherwise it goes away after 8 seconds. Several finishes queue up one after another.
  - Clawd reads Orca's state with `orca agent list --json` every 4 seconds. If Orca isn't installed or running, he checks again every 30 seconds and otherwise carries on as normal.
  - Turn it off with **Orca alerts** in the tray menu.
- **Turn him off** with the power button in the panel footer (or **Turn off** in the tray menu). Open **Floating Clawd** from the desktop icon to bring him back.
- **Tray menu:** open the list, show or hide Clawd, colour, size, Orca alerts, Start with Windows, sign out, turn off.

## On an Android phone

- **Home-screen widget:** Clawd stands on a card with today's list. Tap a task to tick it, tap **What's next?** to add one.
- **App:** the same list, plus rename, reorder, delete with undo, Clawd's colour and the reminder time.
- **One reminder a day**, at 6:00 PM unless you change it. It is one line, such as "3 tasks left today", and it only comes when something is left.
- **Works offline.** Ticks are kept on the phone and sent when there is a connection.
- Changes made on the laptop reach the widget within about 15 minutes, or at once when you open the app or tap the widget's refresh button.

## Set up

1. **Create the backend.** Follow [`supabase/SETUP.md`](supabase/SETUP.md). It takes about five minutes: create a free project, run one SQL file, add your user, and turn off sign-ups.
2. **Configure the desktop app.** Copy `desktop/config.example.json` to `desktop/config.local.json` and paste in your project URL and **anon** key.
   - This file is git-ignored. Never put the `service_role` key in it.
3. **Run it:**

   ```sh
   cd desktop
   npm install
   npm start
   ```

   Sign in with the email and password you created in step 1.

4. **Put it on a phone** (Android 8 or newer, needs Android Studio's SDK on the laptop). The app reads the same `desktop/config.local.json`:

   ```sh
   cd android
   ./gradlew :app:assembleRelease   # → app/build/outputs/apk/release/app-release.apk
   ```

   Copy the APK to the phone, open it, and sign in with the same email and password. Then open **Settings → Add the widget**.

   This APK is signed with your laptop's debug key. It is fine for your own phone and for friends who trust you, but not for a store.

## Build the installer

```sh
cd desktop
npm test          # unit tests (Vitest)
npm run dist      # → desktop/dist/Floating Clawd Setup <version>.exe
```

If `desktop/config.local.json` exists, it is bundled into the installer, so the installed app is ready to sign in. You can also drop a `config.local.json` into `%APPDATA%\floating-clawd\` after installing.

The installer adds a **Floating Clawd** shortcut, with Clawd as its icon, to the desktop and the Start menu. The installed app starts with Windows by default. Turn that off from the tray menu.

`npm run icon` regenerates `desktop/assets/icon.ico` from the sprite.

## How it's built

| Part | Tech |
|------|------|
| Backend | Supabase Postgres: row-level security, Realtime, and email + password auth |
| Desktop | Electron. The main process owns sync and the offline queue; the renderers only draw. |
| Clawd | Pixel grid rendered as SVG (`desktop/src/core/sprite.js`), with pixel-exact hit-testing |
| Phone | Kotlin: Compose for the app, Glance for the widget. Edits are saved on the phone first, then sent to Supabase over plain HTTPS. |
| Panel | Plain HTML/CSS over Windows 11 acrylic, using the Figtree and Silkscreen fonts (OFL) |

- **Phone tests:** `cd android && ./gradlew :app:testDebugUnitTest` draws the real screens and the widget without an emulator, and syncs with a small stand-in server (needs Node). The pictures land in `android/app/build/shots/`.
- **Design:** [`design/mockup.html`](design/mockup.html) and [`design/android-widget-mock.html`](design/android-widget-mock.html)
- **Spec:** [`docs/superpowers/specs/`](docs/superpowers/specs/)
- **Plan:** [`docs/superpowers/plans/`](docs/superpowers/plans/)

Clawd here is an original pixel drawing inspired by Anthropic's mascot. This is a personal project, not affiliated with Anthropic.
