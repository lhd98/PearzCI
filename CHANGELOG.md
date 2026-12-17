# Changelog

All notable changes to this package are documented in this file.

## [0.21.1] - 2026-12-17

### Fixed

- Checkout failed with `Your local changes to the following files would be
  overwritten by checkout` when a submodule moved to a new commit: Unity on the
  build machine had rewritten tracked `.meta` files inside the submodule (e.g.
  Feel/NiceVibrations and Toony Colors Pro demo assets). Before checkout, every
  initialized submodule is now reset to its own HEAD (`git reset --hard`) and
  its untracked files removed (`git clean -fd`). Ignored files are kept, and
  the main repository, including Unity's `Library/`, is not touched.

## [0.21.0] - 2026-12-16

### Added

- Boolean job parameter `CLEAN_ADDRESSABLES` (default `false`). When enabled,
  Android and iOS builds clean Addressables before the game's content packs
  and the player are built: `AddressableAssetSettings.CleanPlayerContent()`,
  Scriptable Build Pipeline `BuildCache.PurgeCache(false)`, and deleting
  `Library/com.unity.addressables`, logged with `[CleanAddressables]`. The
  workspace `Library/` is kept between builds, so bundles could keep old
  content after an asset changed without a GUID change. Projects without
  Addressables skip the step. Nothing changes when the parameter is off or
  not declared.

## [0.20.4] - 2026-12-14

### Fixed

- iOS and WebGL builds renamed the app: the artifact name (product name with
  filename-invalid characters such as `:` replaced by `_`) was passed to Unity
  as `PRODUCT_NAME` and overwrote `PlayerSettings.productName`, so
  `Picture Tile: Solitaire Blast` installed as `Picture Tile_ Solitaire Blast`.
  Unity now receives the Jenkins `PRODUCT_NAME` parameter unchanged, and
  nothing when it is empty (the project's productName is kept). Artifact file
  names are unchanged.

## [0.20.3] - 2026-12-11

### Fixed

- iOS builds silently lost every AppLovin MAX mediation adapter. With External
  Dependency Manager 1.2.187 or newer, Swift Package Manager is on by default:
  the adapters are added as `AppLovin-MAX-Swift-Package-<Network>` packages
  instead of pods, and the AppLovin cleanup matched them by substring and
  removed them all, so the app shipped with AppLovin only. The cleanup now
  removes only the core `AppLovin-MAX-Swift-Package`; adapters added through
  Swift Package Manager fail the build with the fix: set
  `Google.IOSResolver.SwiftPackageManagerEnabled` to `False` in
  `ProjectSettings/GvhProjectSettings.xml` so the adapters use CocoaPods.

## [0.20.2] - 2026-12-11

### Fixed

- Checkout of large repositories (e.g. PBS) timed out after the Git plugin's
  default 10 minutes. Clone/fetch, checkout and submodule updates now allow
  60 minutes each; override with `gitTimeoutMinutes`.

## [0.20.1] - 2026-12-07

### Fixed

- iOS archive failed with `Signing for "..." requires a development team` on
  Swift Package targets when `IOS_DEVELOPMENT_TEAM` was empty. The Team ID now
  falls back to `appleDeveloperTeamID` in the project's
  `ProjectSettings.asset` (after `iosDevelopmentTeam` and the job parameter),
  and the log names the source. This also applies to the team used to create a
  profile for connected-device builds, ahead of the certificate's team.

## [0.20.0] - 2026-12-07

### Added

- Android and iOS builds call the game's optional
  `Game.Editor.Pictures.PicturePackBuilder.TryBuildAllPacks()` before building
  the player; `false` fails the build. Games without that type are unaffected.
- `Upload Remote Content` now also runs for iOS (target `iOS`), including
  device builds. Games with `tools/upload-remote-content.sh` that build iOS
  need the `pearz-cdn-upload` credential and `rclone` on the Mac.

## [0.19.1] - 2026-12-01

### Fixed

- APK and development builds no longer produce and upload `symbols.zip`
  just because an earlier AAB build left `androidCreateSymbols = Public` in
  the workspace's `Library/`. With `ANDROID_CREATE_SYMBOLS` empty they now set
  `Disabled` explicitly; set the parameter to get symbols for them.

## [0.19.0] - 2026-11-26

### Added

- Android store builds (AAB without `DEVELOPMENT_BUILD`) now set
  `EditorUserBuildSettings.androidCreateSymbols = Public` by default, so Unity
  produces native symbols for Crashlytics/Play crash stacks. Optional
  `ANDROID_CREATE_SYMBOLS` parameter (`Public`, `Debugging`, `Disabled`/`None`)
  overrides it; APK and development builds keep the editor's current value
  unless it is set.
- The generated `*.symbols.zip` is renamed to
  `<Name>_<version>_v<versionCode>-symbols.zip`, archived by Jenkins in
  `Verify & Archive Artifact` and uploaded (optional, non-fatal) to the
  version's Google Drive folder.

## [0.18.0] - 2026-11-16

### Added

- `Upload Remote Content` stage for Android/WebGL: when the game repository has
  `tools/upload-remote-content.sh`, Jenkins runs it with the
  `pearz-cdn-upload` credential (`R2_ACCESS_KEY_ID` / `R2_SECRET_ACCESS_KEY`)
  after `Verify & Archive Artifact`, so remote Addressables bundles reach
  Cloudflare R2 before the APK, Drive link or Telegram message. Games without
  the script skip the stage.

## [0.17.2] - 2026-11-13

### Changed

- After a verified Google Drive upload and Telegram notification handling, Android
  build output is removed from the macOS Jenkins workspace and APK/AAB files are
  no longer archived by Jenkins on the Mac. The Drive copy remains available;
  output is retained when the Drive upload fails.
- Renaming `PRODUCT_NAME` or Unity `productName` now keeps the prior APK/AAB/IPA
  on Drive and uploads a separately named artifact instead of deleting the old
  game-name artifact.

## [0.17.1] - 2026-11-13

### Fixed

- Checkout no longer fails with `upload-pack: not our ref` when an old
  superproject commit points at a submodule commit that was never pushed:
  the stage sets `fetch.recurseSubmodules=false` in an existing workspace
  before `git fetch`. Submodules are still updated to the commits HEAD
  points at.

## [0.17.0] - 2026-11-05

### Changed

- APK/AAB/IPA uploaded to Drive now carry the app version in the file name
  (`MyGame_1.0.0.apk`) inside the per-version folder. Rebuilding the same
  version still overwrites the file; the old unversioned file in that folder
  is removed by the existing cleanup.

## [0.16.3] - 2026-10-24

### Changed

- Telegram notifications on every platform (Android, WebGL) no longer include
  the Changes section with commit messages; iOS already dropped it in 0.16.2.

## [0.16.2] - 2026-10-22

### Changed

- iOS Telegram notifications (IPA and device builds) no longer include the
  Changes section with commit messages.

## [0.16.1] - 2026-10-20

### Fixed

- Installing on an iOS device failed with `This provisioning profile cannot be
  installed on this device` on a Mac whose keychain has Apple Development
  certificates from more than one team: `codesign --sign 'Apple Development'`
  was ambiguous, left the app unsigned, and the script carried on to the
  install. The app is now signed with the certificate (by SHA-1) that the
  provisioning profile names, and a signing failure stops the stage with an
  error.
- A development profile that does not include the connected iPhone (for
  example one created while archiving the IPA) is no longer used: the stage
  asks Xcode to register the device and regenerate the profile, and prefers
  the installed profile that lists the device.

## [0.16.0] - 2026-10-20

### Added

- iOS IPA builds set `ITSAppUsesNonExemptEncryption = NO` in `Info.plist`
  before archiving, so TestFlight builds no longer wait at **Missing
  Compliance** for someone to answer the export compliance question. A key the
  game already sets is kept. Games that implement their own (non-exempt)
  encryption opt out with `iosUsesNonExemptEncryption: true`.

## [0.15.0] - 2026-10-20

### Added

- TestFlight upload no longer requires an App Store Connect API key. When
  `appStoreConnectKeyId` / `appStoreConnectIssuerId` are not set, the
  "Upload to TestFlight" stage re-exports the archive with
  `destination = upload`, so Xcode uploads it with the Apple ID signed in under
  **Xcode > Settings > Accounts** for the Jenkins macOS user (the same as
  Organizer's **Distribute App > TestFlight & App Store**). Xcode does not
  change the build number, so the TestFlight build matches the IPA on Google
  Drive. Jobs with an API key keep uploading with `altool`.

## [0.14.7] - 2026-10-20

### Fixed

- 0.14.6 still archived with manual signing for projects that set no
  provisioning profile: it looked for a profile in the exported
  `project.pbxproj`, which has a non-empty `PROVISIONING_PROFILE` line even
  when Unity sets none. The check now reads
  `iOSManualSigningProvisioningProfileID` from Unity's
  `ProjectSettings.asset` instead.

## [0.14.6] - 2026-10-20

### Fixed

- The iOS IPA archive still failed with `"Unity-iPhone" requires a
  provisioning profile`: Unity exports the Xcode project with manual signing
  unless **Automatically Sign** is ticked, and manual signing never fetches a
  profile. When the job names no provisioning profile and the exported project
  names none either, the archive now uses automatic signing with
  `Apple Development` (as the device-install stage already does). A profile set
  in the job or in Unity Player Settings is still used as before.

## [0.14.5] - 2026-10-20

### Fixed

- The iOS IPA archive failed with `"Unity-iPhone" requires a provisioning
  profile` on a Mac that had no profile for the app yet. `xcodebuild archive`
  and `-exportArchive` now pass `-allowProvisioningUpdates`, so automatic
  signing creates or downloads the profiles through the Apple ID signed in
  under **Xcode > Settings > Accounts** for the Jenkins macOS user. Exporting
  an App Store IPA still needs an Apple Distribution certificate, or access to
  the cloud-managed one, for that team.

## [0.14.4] - 2026-10-20

### Fixed

- The iOS "Archive and Export IPA" stage failed with `IOS_DEVELOPMENT_TEAM:
  unbound variable` (or `IOS_PROFILE_SPECIFIER: unbound variable`) when the
  team or provisioning profile was left empty. Jenkins `withEnv` unsets a
  variable whose value is empty, and the stage script runs with `set -u`.

## [0.14.3] - 2026-10-20

### Changed

- Jenkins jobs now use `/Users/pearzgamesfuntap.vn/JenkinsBuilds/<JOB_NAME>`
  for their checkout and Unity cache, including builds on the built-in Mac
  node. Override `workspaceRoot` in the pipeline configuration for another
  machine. Existing workspaces are not moved or deleted; the first build in
  the new location checks out the repository and imports Unity assets again.

## [0.14.2] - 2026-10-16

### Fixed

- Installing on an iOS device with a team that has no registered devices yet
  (a new Personal Team) failed with "Your team has no devices". The step that
  lets Xcode create a missing development profile now targets the connected
  iPhone's UDID instead of `generic/platform=iOS`, so Xcode registers it first.

## [0.14.1] - 2026-10-13

### Changed

- Android AAB `versionName` is now exactly `APP_VERSION` (e.g. `1.0.2`) instead
  of `<APP_VERSION>.<versionCode>`, so Google Play shows the same version as
  Jenkins.

## [0.14.0] - 2026-10-11

### Added

- iOS exports write `Builds/iOS/build-metadata.json`, also when the export
  fails, so a failed iOS build shows Unity's error in Telegram instead of
  "The IPA was not produced.".
- `StreamingAssets/pearz-build-info.txt` (the CI version, for example
  `1.0.0-42`) is now written for iOS and WebGL builds too, so
  `PearzBuildInfo.Version` works on every platform. On WebGL it is loaded
  with `UnityWebRequest`, like on Android.
- iOS IPAs exported with the `app-store` method (the default, or a custom
  export options plist with `app-store`/`app-store-connect`) are compiled
  with the `RELEASE` define, like Android App Bundles. The IPA sent to
  TestFlight is the binary that is later submitted to the App Store, so
  test-only code under `#if !RELEASE` no longer reaches the store.
  Connected-device builds and ad-hoc, development or enterprise exports are
  unchanged. Projects still on an older package version are unaffected.
- The repository checks run `node --check` on the bundled JavaScript.

### Fixed

- A failed WebGL Unity build shows Unity's error in Telegram. The message
  used the metadata field but the metadata was never read for WebGL.
- Android builds no longer reuse the previous build's `build-metadata.json`,
  `mapping.txt` or `<PRODUCT_NAME>_BUILD_INFO.txt`. `Builds/Android` is kept
  between builds, so a project without the SDK report re-sent the old
  fallback build info (with the old version), a build without minify
  uploaded the old mapping, and a Unity crash reported the previous build's
  values. These files are now removed before Unity starts.

### Changed

- The README lists the per-platform agent requirements and `python3`.
- The WebGL guide explains why the loader's `companyName` stays
  `DefaultCompany` (changing it could reset saved browser data) and how to
  override it with `PEARZ_COMPANY_NAME`.

## [0.13.2] - 2026-10-11

### Fixed

- iOS connected-device builds of a Unity project in a subfolder
  (`unityProjectPath`) remove the In-App Purchase capability again. The
  pipeline wrote its device-build marker to the workspace root while
  `BuildEntry` looks for it in the Unity project folder.

### Changed

- PearzCI's scripts and templates (`send-telegram.sh`, `levels-pull.mjs`,
  `cloudflare-pages-deploy.mjs`, ...) are written to the workspace's `@tmp`
  folder instead of the workspace itself, so they no longer show up next to
  the project; leftovers from earlier versions are removed after the build.
- Internal cleanup with no change in behavior: Android, iOS and WebGL start
  Unity through one helper (`pearzUnity.run`), the Telegram senders share one
  code path, Google Drive uploads share one copy helper, and unused
  build/upload timing code is gone.

## [0.13.1] - 2026-10-11

### Fixed

- The Telegram commit list now really starts at the last successful build.
  The Jenkins checkout changelog was read first, and it only covers changes
  since the previous build, failed or not, so the commits of a failed build
  were missing from the next message. It is now used only when there is no
  successful build to compare with. Merge commits are left out, as in the
  Jenkins changelog.
- Leading `-`, `*` and `•` bullets in commit bodies are stripped in the
  Telegram commit list again; the pattern never matched.
- An iOS job without a `STRIP_ENGINE_CODE` parameter no longer fails in Unity
  with `STRIP_ENGINE_CODE phải là true/false`: the missing parameter was
  passed as the text `null`. It now keeps the Project Settings value.
- iOS IPA builds archive from `Unity-iPhone.xcworkspace` when the export has
  one (CocoaPods through the External Dependency Manager), so the Pods are
  linked; connected-device builds already did this. Paths and provisioning
  profile names with spaces are passed intact, and the Xcode log is printed
  in the console when the archive or export fails.
- The Editor assembly no longer needs iOS Build Support to compile, so the
  package works on machines that only build Android or WebGL.
- A long Telegram message no longer gets rejected as a whole. It used to be
  cut at 4096 characters of HTML, which could stop inside a tag; now whole
  commit lines are dropped from the commit list instead, and the `Error`
  block is limited to 1000 characters. When Telegram does reject a message,
  the Jenkins log shows the reason it gave.
- Signing in to the level store can no longer redirect to another site:
  `return=/\evil.com` and similar paths were accepted.

## [0.13.0] - 2026-10-10

### Changed

- Android App Bundle builds (`BUILD_APP_BUNDLE`) are now always compiled with
  the `RELEASE` scripting define, so store builds can compile out test-only
  code with `#if !RELEASE` without anyone having to fill in
  `SCRIPTING_DEFINE_SYMBOLS`. The define is added on top of the project's or
  the parameter's symbols for that build only and is not written to
  ProjectSettings. APK, iOS and WebGL builds are unchanged. Editor code does
  not see the define; build steps can read the `BUILD_APP_BUNDLE` environment
  variable instead.

## [0.12.1] - 2026-10-10

### Changed

- Documentation only: the web-tool guide now gives the PowerShell form of the
  `webtool-publish.mjs` and `levels-pull.mjs` commands, the command that sets
  `CLOUDFLARE_API_TOKEN` once per Windows account, and a `publish-webtool.bat`
  template to copy into a Unity project.

## [0.12.0] - 2026-10-09

### Added

- `levels-pull.mjs`: downloads a project's level store into the Unity project
  (`"levels": { "pull": "Assets/..." }` in `WebTool/pearz-tool.json`): one
  file per level plus `_catalog.json` with the play order, revisions, enabled
  flags and meta. It needs no token, rewrites only files that changed and
  removes only files it wrote before.
- With `"pullOnBuild": true`, every Jenkins build (Android, iOS, WebGL) pulls
  the store into the workspace before the Unity build, and stops if the store
  cannot be read. Without it, builds use what is in git, as before.

## [0.11.0] - 2026-10-09

### Added

- Level store for a game's web-tool. With `"levels"` in
  `WebTool/pearz-tool.json`, the tool site gets an API at `/api/...` backed by
  a D1 database (created and bound on the first deploy): levels are opaque
  blobs with a revision, an order, an enabled flag, a small JSON `meta` and a
  history. Reads are public (`/api/levels`, `/api/levels/<id>`,
  `/api/bundle`); writes go through `/api/edit/` behind Cloudflare Access and
  the API verifies the Access token itself. Saving against a stale revision is
  refused instead of overwriting.
- `pearzTool.levels` on the frame page: `list`, `get`, `save`, `update`,
  `remove`, `reorder`, `history`, `restore`, `me`, `login`.

Projects without `"levels"` are deployed exactly as before.

## [0.10.1] - 2026-10-09

### Fixed

- `cloudflare-pages-deploy.mjs` no longer crashes Node on Windows with
  `Assertion failed: !(handle->flags & UV_HANDLE_CLOSING)` when it stops on an
  error after a Cloudflare request.
- The token instructions now ask for `Account Settings: Read` next to
  `Cloudflare Pages: Edit`. A token with only the Pages permission can deploy
  but cannot list its account, so the deploy stopped with "cannot see any
  account"; the message now says which permission to add.

## [0.10.0] - 2026-10-09

### Changed

- A game with a web-tool is now deployed as two Pages projects: the Unity
  build goes to `<project>-game` (its `*.pages.dev` address, created on the
  first run) and the domain serves a small frame page that embeds the build in
  an `iframe` next to the game's panel. `WEB_DOMAIN` and the job stay the
  same. The first build after upgrading moves the game to a new origin, so
  progress saved in the browser starts over once. Games without a `WebTool/`
  folder are deployed exactly as before.
- `pearzTool.ready` no longer resolves with `unityInstance`; the game runs in
  another frame and is reached through `pearzTool.send` / `pearzTool.post`.

### Added

- `tools/webtool-publish.mjs`: republishes the frame page and `tool/` from a
  developer machine without a Unity build (`--domain`, or `domain` in
  `WebTool/pearz-tool.json`; `--watch` republishes on every save). It never
  creates projects or touches DNS or the game build.
- `Pearz.CI.PearzTool` in the runtime assembly: `On`/`Off` receive what the
  panel sends with the new `pearzTool.post(channel, data)`, `Emit` reports
  back to `pearzTool.on`. A game no longer needs its own bridge GameObject or
  `.jslib`.

### Fixed

- `cloudflare-pages-deploy.mjs` can run wrangler on Windows.

## [0.9.1] - 2026-10-09

### Fixed

- When `unityProjectPath` (or `UNITY_PROJECT_PATH`) points at a folder with no
  Unity project but the repository root has one, the build uses the root
  instead of failing. Older projects with Unity at the root no longer need
  their job config changed.

## [0.9.0] - 2026-10-09

### Added

- Web-tool layout for WebGL builds. A Unity project that has
  `WebTool/panel.html` (`webToolDir` to change the folder) is deployed with
  the game frame on the left and the game's panel on the rest of a landscape
  screen; `tool.css` and `tool.js` are linked when present and the whole
  folder is published under `tool/`. Portrait or narrow screens hide the
  panel. Projects without the folder get the 9:16 page as before.
- `window.pearzTool` on the WebGL page, for a game's `tool.js`: `ready`,
  `send` (calls a GameObject method through `SendMessage`), `saveFile`,
  `openFile`, and `on`/`emit` for messages from the game. Payloads are passed
  through untouched.

## [0.8.2] - 2026-10-08

### Added

- `WEBGL_EXCLUDE_PACKAGES` (or `webExcludePackages`): Unity packages removed
  from the workspace `Packages/manifest.json` and `packages-lock.json` before
  a WebGL build, for native SDKs that do not compile for the web. The
  repository is untouched; the next checkout restores the manifest.

## [0.8.1] - 2026-10-07

### Fixed

- Jenkins failed to load 0.8.0 with "Method too large" because the pipeline
  method grew past the JVM limit. The WebGL steps (`vars/pearzWebGL.groovy`)
  and the Google Drive upload (`vars/pearzDrive.groovy`) now live outside
  the pipeline method, and Android and WebGL share one Unity invocation.

## [0.8.0] - 2026-10-07

### Added

- `BUILD_PLATFORM=WebGL`: builds a Unity WebGL player
  (`BuildEntry.BuildWebGL`) and deploys it to Cloudflare Pages. Reloading the
  site plays the new build. A job needs only `WEB_DOMAIN` (for example
  `pg05.pearz.space`) and `CLOUDFLARE_CREDENTIAL`; the Cloudflare account and
  the Pages project are found from the token and the domain, and a new domain
  gets its own project, custom domain and CNAME. The game renders at
  1080x1920 inside a 9:16 frame (`webResolution` config to change it).
- The Telegram notification of a WebGL build carries the play link.
- `Documentation~/webgl-cloudflare-pages.md`: setup and troubleshooting.

### Removed

- `BuildEntry.BuildWindows` and its Windows build settings. Selecting
  `Windows` as `BUILD_PLATFORM` now fails as an unsupported platform.

## [0.7.5] - 2026-10-07

### Changed

- The Telegram message that carries the build file (`telegramSendFile`) no
  longer includes the Changes section, instead of a shortened commit list.
  The text message sent when the file cannot be sent, and every message
  without a file, still list the commits.

## [0.7.4] - 2026-10-07

### Changed

- With `telegramSendFile`, the APK/AAB and the build notification are now one
  Telegram message: the file with the notification as its caption, instead of
  a message followed by a file reply. A caption is limited to 1024 characters,
  so the oldest commits in the list are replaced by a count until it fits. If
  the file cannot be sent, the full text message is sent instead. Jobs without
  `telegramSendFile`, failed builds and iOS builds are unchanged.

## [0.7.3] - 2026-10-07

### Added

- `telegramApiUrl` and `telegramSendFile` pipeline options. With a local
  `telegram-bot-api` server, successful Android builds send the APK/AAB to
  Telegram as a reply to the build message (files up to 2 GB). A failed file
  send only logs a warning. Defaults keep the current behavior.

## [0.7.2] - 2026-10-06

### Changed

- After a verified Google Drive upload, the version folder drops older
  artifacts of the same type (APK, AAB or IPA) and their build info files,
  so renaming `PRODUCT_NAME` or the Unity productName within one version
  leaves a single file instead of several.
- After an Android build, APK/AAB files from earlier names are deleted from
  `Builds/Android` in the workspace; only this build's artifact is kept.

## [0.7.1] - 2026-10-06

### Fixed

- The Git LFS step now finds git-lfs installed by Homebrew
  (`/opt/homebrew/bin`, `/usr/local/bin`) even when the Jenkins service PATH
  does not include it, and configures the LFS filters with the absolute
  git-lfs path so Git commands in other steps keep working.

## [0.7.0] - 2026-10-06

### Fixed

- The Checkout stage now downloads Git LFS content for the repository and any
  submodule that declares `filter=lfs` in `.gitattributes`. Previously LFS
  files stayed as pointer files, so Unity failed with missing-namespace
  compiler errors for DLLs stored in LFS. Projects without LFS are unaffected;
  projects with LFS fail early with a clear message when git-lfs is missing
  on the agent.

## [0.6.89] - 2026-10-03

### Added

- The iOS device stage creates a missing development provisioning profile
  automatically. When no installed profile matches the app's bundle id (new
  game, changed bundle id, or an expired 7-day Personal Team profile), it runs
  `xcodebuild -allowProvisioningUpdates -allowProvisioningDeviceRegistration`
  with automatic signing so Xcode generates and installs the profile, then
  signs and installs as before. Requires an Apple ID signed in under
  **Xcode > Settings > Accounts** for the Jenkins macOS user. The team comes
  from `iosDevelopmentTeam` / `IOS_DEVELOPMENT_TEAM`, or from the `OU` of the
  keychain's `Apple Development` certificate.

## [0.6.88] - 2026-10-03

### Fixed

- The iOS device stage builds the unsigned app for `generic/platform=iOS`
  instead of `-destination id=<UDID>`. Xcode only lists a phone as a
  destination while its CoreDevice tunnel is open, so a paired device that
  `devicectl` reports as `available (paired)` failed with "Unable to find a
  destination matching the provided destination specifier". The app is still
  signed afterwards and installed with `xcrun devicectl`.

## [0.6.87] - 2026-10-03

### Fixed

- iOS device auto-detection now also accepts a paired physical iPhone whose
  CoreDevice tunnel is not open yet (`available (paired)`, e.g. locked screen
  or network-attached). Previously the install stage failed with "không thấy
  iPhone nào cắm dây và đã pair" even though the device was paired.

## [0.6.86] - 2026-10-02

### Added

- Telegram build notifications support the optional `TELEGRAM_SILENT` Jenkins
  boolean. When enabled, messages are delivered without sound or vibration;
  when omitted, the existing notification behaviour is preserved.

## [0.6.85] - 2026-09-29

### Added

- Android builds support the optional `DEVELOPMENT_BUILD` Jenkins boolean. It
  defaults to `false`; when enabled PearzCI passes Unity
  `BuildOptions.Development` to the player build.

## [0.6.84] - 2026-09-29

### Fixed

- Android device install now preserves whitespace in mDNS device serials. A
  paired phone whose mDNS name contains a space (such as `Pixel (2)`) was
  incorrectly treated as disconnected, even though `adb devices` reported it
  as `device`.

## [0.6.83] - 2026-09-29

### Fixed

- Android device install waits up to 8 seconds (`PEARZ_ADB_MDNS_WAIT`) for
  mDNS to reconnect paired phones before falling back to `adb connect`. When
  the adb server had been stopped during the build (Unity uses its own adb),
  the freshly started server had no device yet, so the install connected by
  IP and mDNS added a second session to the same phone moments later.

## [0.6.82] - 2026-09-28

### Fixed

- Android device install only runs `adb reconnect offline` and `adb connect`
  when no device is connected. Connecting to a phone that mDNS had already
  connected opened a second TLS session to it (listed as both
  `adb-...._adb-tls-connect._tcp` and `ip:port`), and phones tend to drop one.

## [0.6.81] - 2026-09-28

### Fixed

- Android device install no longer kills the user's adb server. When an adb
  server is already running, the install uses that server's own adb binary
  instead of the resolved one (usually Unity's bundled adb). A different adb
  version would otherwise restart the server on `start-server`, dropping every
  Wireless debugging connection on the Mac.

### Added

- `adbExe` falls back to the `PEARZ_ADB_EXE` environment variable, so jobs
  without their own Jenkinsfile can pin adb from the Jenkins node settings
  (e.g. `/opt/homebrew/bin/adb`).

## [0.6.80] - 2026-09-26

### Changed

- APK builds use Unity's default ZIP compression again instead of LZ4, giving
  the smallest APK (AntVoxel: 76.8 MB with ZIP vs 79.1 MB with LZ4). AAB
  release builds keep LZ4HC. `BUILD_INFO.txt` reports `Default (ZIP)` for APKs.
  This is a Unity package change: update PearzCI in the project to apply it.

## [0.6.79] - 2026-09-26

### Changed

- The Android device install and iOS connected-device build scripts moved out
  of Groovy strings into `resources/com/pearz/ci/android-install-devices.sh`
  and `ios-device-install.sh`, run through the new `pearzScript.run` helper
  (written to the workspace `@tmp` folder). Behaviour is unchanged.

### Added

- The PR checks now ShellCheck these scripts and run
  `android-install-devices.sh` against a stub adb in eight scenarios, including
  unset environment variables (the cause of the 0.6.78 fix).

## [0.6.78] - 2026-09-26

### Fixed

- `ANDROID_INSTALL_TO_DEVICE` with an empty `ANDROID_DEVICE_SERIAL` stopped with
  `PEARZ_ADB_SERIALS: unbound variable` (Jenkins drops empty environment
  variables) and reported `Install failed` / `UNSTABLE`. It now installs on
  every connected device, or reports `Skipped: no device connected` and keeps
  the build `SUCCESS` when none is connected.

## [0.6.77] - 2026-09-26

### Changed

- Split the 2,600-line mobile pipeline: helpers moved to `vars/pearzAndroid`
  (adb install, build metadata, BUILD_INFO, AAB version code),
  `vars/pearzIos` (Info.plist, BUILD_INFO, TestFlight upload),
  `vars/pearzTelegram` and `vars/pearzGitChanges`. The stages stay in
  `pearzUnityMobilePipeline`; behaviour is unchanged.

## [0.6.76] - 2026-09-26

### Changed

- A new build no longer aborts the running one (`disableConcurrentBuilds()`
  without `abortPrevious`), so manual builds such as release AABs always
  finish. A webhook-triggered build is skipped as `NOT_BUILT`, without a
  Telegram message, when a newer webhook build is already queued at its start
  or right before the Unity build.

### Added

- `tools/cleanup-legacy-drive-folders.sh` lists (default) or deletes
  (`--delete`) Google Drive folders from the pre-0.6.66 per-build layout
  (`<job>/apk|aab|ios/…`, `<job>/<version>-<build>/`). The new
  `<job>/<APP_VERSION>/` folders are never touched.

## [0.6.75] - 2026-09-26

### Removed

- **Breaking:** Windows Jenkins agents are no longer supported. Android and iOS
  builds run only on a macOS agent (Mac Mini); every `bat`/PowerShell branch,
  `send-telegram.ps1`, `read-build-metadata.ps1` and the `windowsUnityHubRoot`
  / `windowsRcloneExe` settings were removed. A build on another OS fails in
  `Prepare Build Variables`.
- **Breaking:** the Windows standalone player pipeline
  (`pearzUnityWindowsPipeline`, `BUILD_PLATFORM=Windows`) was removed because it
  required a Windows agent. `BuildEntry.BuildWindows` remains in the Unity
  package for manual use.

## [0.6.74] - 2026-09-26

### Added

- Release automation: merging a new `package.json` version into `main` now
  creates the `vX.Y.Z` tag, moves `upm` to that commit and sends the Telegram
  release notice through GitHub Actions. Manual tagging and `upm` pushes are no
  longer needed.
- Pull request checks: version consistency across `package.json`,
  `version.txt` and `CHANGELOG.md` (higher than the base branch, not already
  tagged, no duplicate sections), Groovy syntax for `vars/` and `jenkins/`, and
  shell script checks.

## [0.6.73] - 2026-09-26

### Fixed

- Wireless Android devices that adb dropped while the phone still showed the
  Mac as connected are reconnected before the install: PearzCI runs
  `adb reconnect offline`, then `adb connect` for every device found by
  `adb mdns services` and for addresses that connected recently (kept in
  `~/.pearz-ci/adb-known-devices.txt` on the agent, last 20). A device listed
  under both its mDNS name and `ip:port` is installed only once.

## [0.6.72] - 2026-09-26

### Fixed

- Android builds now apply compression via `BuildOptions`, chosen by build
  type: APK uses LZ4 and AAB uses LZ4HC. Unity's Build Settings value lives in
  the uncommitted `Library/` folder, so CI previously always built and
  reported `Default (ZIP)`.

## [0.6.71] - 2026-09-25

### Fixed

- Android build reports now translate Unity's internal `-1` compression value
  to `Default (ZIP)` instead of displaying the raw sentinel value.

## [0.6.70] - 2026-09-25

### Added

- Android `BUILD_INFO.txt` now reports the Unity Player Settings compression
  method. SDK-generated reports are updated in place; the CI fallback report
  includes the same field.

## [0.6.69] - 2026-09-25

### Changed

- Android Verify now preserves an SDK-generated `*_BUILD_INFO.txt` when
  available, and otherwise creates a minimal CI build report from the build
  metadata so projects without the legacy SDK can still archive and upload.
- Android APK/AAB artifact names now use the Jenkins `PRODUCT_NAME` override
  when provided, otherwise Unity's `productName` from Project Settings. The
  Jenkins job name is no longer used as an app artifact name.

## [0.6.67] - 2026-09-25

### Added

- Unity projects can now live in a relative subdirectory of the repository via
  the `unityProjectPath` pipeline option.

### Changed

- Android builds fall back to Unity's default Player Settings signing when no
  explicit keystore is configured and the project convention keystore is absent.
  An explicit `KEYSTORE_PATH` still fails fast when its file is missing.

## [0.6.66] - 2026-09-25

### Changed

- **Breaking:** `APP_VERSION` is now required for Android and iOS builds and
  may contain only digits and dots (for example `1.0.0`). Builds with an empty
  or invalid value fail in `Prepare Build Variables`.
- Google Drive now keeps one folder per version:
  `<driveRoot>/<job>/<APP_VERSION>/`. APK, AAB and IPA of that version share the
  folder under stable names (`<product>.apk`, `<product>.aab`,
  `<product>.ipa`), and rebuilding the same version overwrites the previous
  file instead of creating a new folder per build. Build info files and
  `mapping.txt` get a per-type suffix (`<product>_APK_BUILD_INFO.txt`,
  `mapping-aab.txt`) so APK and AAB do not overwrite each other. A build
  without a mapping file removes the stale mapping of the same type.
  Existing per-build folders (`apk/1.0.0-157/`) are left untouched.

### Added

- Optional `ANDROID_VERSION_CODE` Jenkins parameter to set the APK/AAB version
  code explicitly. When empty, APKs keep code `1` and AABs keep using the
  per-job counter; a manual AAB code at or above the counter advances it.

## [0.6.65] - 2026-09-24

### Added

- Android APK builds can now be installed automatically via adb on devices
  connected to the Jenkins agent, over USB or Android 11+ Wireless debugging
  (paired devices are reconnected by adb's mDNS auto-connect). Enable the
  Boolean `ANDROID_INSTALL_TO_DEVICE` parameter (or
  `androidInstallToDevice: true`). The optional `ANDROID_DEVICE_SERIAL`
  limits the install to specific serials. adb is resolved from `adbExe`,
  `ANDROID_HOME`/`ANDROID_SDK_ROOT`, Unity's bundled Android SDK, then `PATH`,
  and its server is kept alive between builds.
- When no device is connected the install is skipped and the build stays
  `SUCCESS`. An install failure marks the build `UNSTABLE` without blocking the
  Google Drive upload or notifications. AAB builds skip this stage. The result
  is shown on the Telegram `Install:` line.

### Changed

- The Generic Webhook Trigger repository JSON path and the provider name shown
  in the build cause are configurable through `webhookRepositoryJsonPath`
  (default `$.repository.full_name`) and `webhookProviderName` (default
  `GitHub`).

## [0.6.64] - 2026-08-24

### Fixed

- After an AAB is built, PearzCI now restores the generated Gradle project's
  `versionName` to the base version before the pipeline archives or uploads the
  AAB. APK builds also verify that generated project is at the base version
  before Gradle runs. This prevents an AAB's `<base>.<versionCode>` value from
  persisting in `Library/Bee` and invalidating the cache used by later APK
  builds. The generated AAB is already complete and signed before restoration.

## [0.6.63] - 2026-08-24

### Changed

- Android AAB builds now patch only the generated `launcher/build.gradle`
  `versionName` to `<base version>.<AAB versionCode>` (for example,
  `1.0.0.13`). This gives each Google Play upload a readable version matching
  its package version code, without changing `ProjectSettings` per AAB build.
  APK builds continue to use the stable base version, so an AAB release does
  not invalidate the cache used by later APK builds. The base version remains
  `APP_VERSION` when supplied by Jenkins, otherwise
  `PlayerSettings.bundleVersion`; Jenkins build numbers remain in artifact
  names and build metadata.

## [0.6.62] - 2026-08-22

### Fixed

- Added the missing `.meta` files for the `Runtime/` folder, the
  `Pearz.CI` assembly definition and `PearzBuildInfo.cs`. Without them
  Unity treated the new runtime helper from 0.6.61 as immutable-folder
  assets and logged `has no meta file, but it's in an immutable folder.
  The asset will be ignored.`, so `PearzBuildInfo` never compiled into
  the game.

## [0.6.61] - 2026-08-22

### Added

- Runtime helper `Pearz.CI.PearzBuildInfo` (new `Pearz.CI` runtime assembly)
  auto-loads `StreamingAssets/pearz-build-info.txt` at
  `RuntimeInitializeOnLoadMethod(BeforeSceneLoad)` and exposes it
  synchronously: `PearzBuildInfo.Version` returns the loaded string,
  `PearzBuildInfo.VersionOrFallback` falls back to `Application.version` when
  the file has not loaded yet (e.g. in the Editor, or for the very first
  frames on Android while the `UnityWebRequest` load is in flight). Game
  code no longer needs its own coroutine to read the CI build number
  injected in 0.6.60.

## [0.6.60] - 2026-08-22

### Added

- Android CI builds now embed a `pearz-build-info.txt` file inside the APK's
  StreamingAssets containing the full CI version string (e.g. `1.0.0-244`).
  Game code can read it at runtime via `UnityWebRequest` on
  `Path.Combine(Application.streamingAssetsPath, "pearz-build-info.txt")` and
  display exactly which Jenkins build the tester is running, without having
  to stamp the AndroidManifest `versionName` (which invalidates Gradle's
  configuration cache). The file is only rewritten when the content changes,
  so `mergeReleaseAssets` stays UP-TO-DATE for retries of the same build
  number.

## [0.6.59] - 2026-08-22

### Changed

- Android package `versionName` is no longer suffixed with the Jenkins build
  number. It stays at the base value from `PlayerSettings.bundleVersion`
  (e.g. `1.0.0`), matching pre-v0.6.20 behaviour. The `AndroidVersionName`
  post-processor introduced in 0.6.56 rewrote `launcher/build.gradle` on
  every build, which invalidated Gradle's configuration cache and slowed
  large projects with many dependencies by 1–2 minutes per build. Testers
  still identify the exact build through the file name on Google Drive
  (`<product>-<build>.apk` / `.aab`) and through `build-metadata.json`.

## [0.6.58] - 2026-08-22

### Fixed

- Android Gradle cache is no longer wiped every time the Jenkins workspace is
  cleaned or rotated. `GRADLE_USER_HOME` moved from `$WORKSPACE/.gradle` to a
  per-job directory outside the workspace
  (`$HOME/.gradle-jenkins/$JOB_BASE_NAME`, `$USERPROFILE` on Windows agents),
  so `CLEAN_WORKSPACE=true` and Jenkins workspace switches (`@2`, `@tmp`) keep
  the warm AGP/Kotlin/dependency caches and R8/AAPT2 state intact. Jobs stay
  isolated from each other, so the concurrent `gradle --stop` protection from
  0.6.55 still holds.

## [0.6.57] - 2026-08-21

### Fixed

- Android AAB output now uses a stable local filename just like APK output, so
  each new AAB replaces the previous workspace artifact instead of accumulating
  one file per Jenkins build. Jenkins archives and Google Drive uploads still
  use build-numbered names, preserving release history.

## [0.6.56] - 2026-08-21

### Fixed

- Android CI builds no longer write the Jenkins build number into
  `PlayerSettings.bundleVersion` before Unity creates player data. That write
  dirtied `ProjectSettings.asset` on every run and forced a costly Gradle
  rebuild. The generated Android launcher project now receives the version
  name immediately before Gradle runs, preserving Unity's incremental
  player-data cache while APK/AAB version names still use
  `<base version>-<build number>`.

## [0.6.55] - 2026-08-20

### Fixed

- Concurrent Jenkins jobs building on the same agent no longer break each
  other's Gradle builds. They shared `~/.gradle`, so when one job's Unity
  teardown ran `gradle --stop` it stopped the busy Gradle daemon of another
  job mid-R8, failing that build with `Gradle build daemon has been stopped:
  stop command received`. `GRADLE_USER_HOME` now points at the per-job
  `$WORKSPACE/.gradle`, isolating each job's daemons and caches so a stop from
  one job cannot reach another; a job also reuses its own warm daemon across
  builds instead of starting a cold one whenever a shared daemon is busy.

## [0.6.54] - 2026-08-20

### Fixed

- Telegram build notifications now list APK, AAB, and IPA download links before
  the Build Info link.

## [0.6.53] - 2026-08-19

### Removed

- The optional Android Gradle profiling stage. It reran the Unity-generated
  Gradle project with `--rerun-tasks`, unnecessarily adding several minutes to
  profiled CI builds.
## [0.6.52] - 2026-08-19

### Added

- Optional `PROFILE_GRADLE` Android/macOS diagnostic parameter. When enabled,
  PearzCI reruns the Unity-generated Gradle project with Gradle profiling and
  archives the HTML report plus `gradle-profile.log`, without affecting the
  build artifact or the AAB version-code counter.

## [0.6.51] - 2026-08-18

### Fixed

- Connected-iPhone auto-detection now supports CoreDevice's current
  `properties` JSON schema as well as its legacy fields. It also accepts
  exactly one physical device reported as `connected` when its wired/pairing
  details are unavailable, so a newly trusted iPhone is not treated as absent.

## [0.6.50] - 2026-08-17

### Fixed

- Android Jenkins builds now use the Unity Project Settings version as their
  base version when `APP_VERSION` is empty, and append the Jenkins build number
  in both cases. For example, Project Settings version `1.0.0` on build `67`
  is exposed through `Application.version` as `1.0.0-67`.
## [0.6.49] - 2026-08-16

### Added

- Auto-derivation of the connected-device provisioning profile. When no device
  profile is configured, PearzCI derives the Xcode-managed name `iOS Team
  Provisioning Profile: <bundle id>` from the built app's bundle identifier, so
  a device-only job needs no iOS signing lines in its pipeline script. An
  explicit `iosDeviceProvisioningProfileSpecifier`,
  `iosProvisioningProfileSpecifier`, or `IOS_PROVISIONING_PROFILE_SPECIFIER`
  still overrides it. The profile file must already be installed on the Mac
  (a one-time Xcode signing step per new game — see the README).

### Changed

- The connected-device build no longer requires a provisioning-profile
  specifier up front. When the installed profile is not found, the error now
  explains the one-time Xcode provisioning step for a new game.

## [0.6.48] - 2026-08-16

### Changed

- Renamed the shared build pipeline from `pearzUnityAndroidPipeline` to
  `pearzUnityMobilePipeline`, since it builds both Android and iOS (Windows has
  its own `pearzUnityWindowsPipeline`). Jobs that use the recommended
  `pearzUnityPipeline()` dispatcher need no change. **Breaking** only for jobs
  that call `pearzUnityAndroidPipeline(...)` directly in their pipeline script:
  update the name to `pearzUnityMobilePipeline(...)`.

## [0.6.47] - 2026-08-16

### Added

- `iosDeviceProvisioningProfileSpecifier` config key for connected-device
  builds. IPA export needs a distribution profile while a device build needs a
  development one, so the two now have separate keys and can both be pinned in
  the job's pipeline script. The device key falls back to
  `iosProvisioningProfileSpecifier`, then to the
  `IOS_PROVISIONING_PROFILE_SPECIFIER` parameter, when unset.

### Removed

- The stale `pearzUnityIosPipeline` entry point. It predated the shared
  Android/iOS graph's connected-device improvements (auto-detected UDID, no
  required development team) and still forced `IOS_DEVICE_UDID` and
  `IOS_DEVELOPMENT_TEAM`. Build iOS through `pearzUnityPipeline(platform:
  'iOS')` (or `pearzUnityAndroidPipeline(mobilePlatform: 'iOS')`), which covers
  IPA export, TestFlight upload, and connected-device installs in one job.

## [0.6.46] - 2026-08-16

### Removed

- The `RELEASE_BUILD_NUMBER` parameter. It let an AAB reuse a tested APK's
  Jenkins build number so the pair shared one version name/Drive folder. Now
  that APK, AAB, and iOS artifacts each go to their own Drive folder, every
  build simply uses the current `BUILD_NUMBER`. The AAB Google Play version
  code is still managed independently by the per-job counter.

## [0.6.45] - 2026-08-16

### Removed

- The `TARGET_ARCHITECTURES` parameter. Android builds now always target both
  `ARMv7` and `ARM64` instead of offering an `ARM64`-only choice, so there is
  no architecture parameter left to configure.
- The `UNITY_DEVELOPMENT_BUILD` and `SCRIPT_DEBUGGING` parameters across the
  Android, iOS, and Windows pipelines. PearzCI produces release/distribution
  artifacts (tester APK, Play AAB, App Store/TestFlight IPA, device dev-install)
  that never used Unity development builds, so both builds always run with
  `BuildOptions.None`.

## [0.6.44] - 2026-08-15

### Changed

- Simplified connected-iPhone (device) builds so a test build needs only
  `IOS_BUILD_TO_DEVICE=true`. `IOS_DEVICE_UDID` may be left empty: the pipeline
  auto-detects the single wired, paired device via `xcrun devicectl list
  devices`, using its `hardwareProperties.udid`, and fails with the device list
  when zero or several are connected so you can set `IOS_DEVICE_UDID`
  explicitly. Device builds now always use the `Debug` configuration.
  `IOS_PROVISIONING_PROFILE_SPECIFIER` is best set once in the job's pipeline
  script as `iosProvisioningProfileSpecifier`; the parameter still works as a
  per-build override.

### Removed

- The `IOS_DEVELOPMENT_TEAM` requirement for connected-device builds. It was
  never used by the device build's signing (which signs with `Apple Development`
  plus the installed provisioning profile); it is still read and used for IPA
  export.

## [0.6.43] - 2026-08-15

### Changed

- Consolidated the Jenkins Stage View from 18 stages to 10 without changing any
  build behaviour. Android and iOS still share one pipeline and one Stage View;
  only intermediate stages were folded into the adjacent stage that already ran
  under the same condition: `Show Parameters` into `Validate Unity`; `Remove
  duplicate AppLovin SPM dependency` into `Build Unity iOS`; `Read Build
  Metadata` and `Archive Artifact` into a combined `Verify & Archive Artifact`;
  and `Validate rclone`, `Verify Google Drive Upload`, `Create Public Link` and
  `Archive Notification Artifacts` into `Upload to Google Drive`. Trade-off: a
  failure in any Google Drive sub-step now shows on the single `Upload to Google
  Drive` column, so read the stage log to see which step failed. README documents
  the resulting stage list.

## [0.6.42] - 2026-08-15

### Changed

- The device build passes `-destination-timeout` to `xcodebuild`, defaulting to
  300 seconds instead of Xcode's 30. A phone still running "Preparing device
  for development" — common right after an iOS update — became available later
  than the default allowed, so the build failed with `Timed out waiting for all
  destinations` even though the device was fine a minute later. Override with
  `iosDestinationTimeoutSeconds`. This does not rescue a genuinely broken
  pairing; that still has to be fixed on the Mac.

## [0.6.41] - 2026-08-15

### Fixed

- iOS notifications lost the `Version` line whenever `APP_VERSION` and
  `IOS_BUILD_NUMBER` were both empty, because the message was built from those
  parameters alone. It now reads `CFBundleShortVersionString` and
  `CFBundleVersion` from the `Info.plist` of the exported Xcode project, so it
  reports the version that was actually built; the parameters remain the
  fallback for a build that fails before the export.

### Changed

- `IOS_BUILD_NUMBER` defaults to the Jenkins `BUILD_NUMBER` when the parameter
  is empty. Unity previously kept the project's own `CFBundleVersion`, so every
  iOS build carried the same one and App Store Connect would reject the second
  and later TestFlight uploads as duplicates. `APP_VERSION` is left alone on
  purpose: it becomes `CFBundleShortVersionString`, which Apple requires to be
  period-separated numbers, so the `<version>-<build>` form used for Android
  and for Drive folder names cannot be reused there.

## [0.6.40] - 2026-08-15

### Changed

- Google Drive is now split by artifact type and then by version:
  `<driveRoot>/<jobName>/{apk,aab,ios}/<version>/`. APK and AAB no longer share
  a version folder, and iOS gets version folders instead of one flat job folder
  where every build overwrote the one before it. Each folder holds the artifact
  and its `<PRODUCT_NAME>_BUILD_INFO.txt`.
- The iOS build info file drops the build-number suffix added in 0.6.39; its
  version folder now keeps builds apart.

### Added

- `UPLOAD_TO_TESTFLIGHT` submits the exported IPA to App Store Connect with
  `xcrun altool --upload-app`, after the Drive upload so a failed submission
  still leaves a downloadable build. It authenticates with an App Store Connect
  API key from a Jenkins **Secret file** credential
  (`appStoreConnectApiKeyCredentialsId`, default `appstore-connect-api-key`)
  plus `APP_STORE_CONNECT_KEY_ID` and `APP_STORE_CONNECT_ISSUER_ID`. The key is
  copied into `$WORKSPACE/private_keys` only for the duration of the upload,
  because `altool` reads it only from a file named `AuthKey_<KeyID>.p8`.
- Telegram shows a `TestFlight` line for iOS builds that ran the upload, and a
  failed upload is reported as such rather than as a missing IPA.

## [0.6.39] - 2026-08-15

### Added

- iOS builds now collect `<PRODUCT_NAME>_BUILD_INFO.txt` as well. The file is
  written by the FGSDK integration in the Unity project, and on iOS it lands
  somewhere under `Builds/iOS` rather than beside the artifact, so the pipeline
  searches that tree — the exact name first, then any `*_BUILD_INFO.txt` — and
  archives, uploads, and links whatever it finds. Its Drive name carries the
  artifact build number because the iOS Drive folder is not split per version.
  A missing file does not fail the build; the `Build Info` line falls back to
  the Drive folder link it used before.

## [0.6.38] - 2026-08-15

### Changed

- Android APK builds now use a fixed Android version code of `1` instead of the
  Jenkins `BUILD_NUMBER`. Testers identify a build by its version name
  (`<BUILD_NUMBER>` or `<APP_VERSION>-<BUILD_NUMBER>`), so the code does not need
  to increase; keeping it constant also lets any APK be reinstalled over another
  without Android blocking it as a downgrade. AAB builds are unchanged and keep
  their separate auto-incrementing per-job counter for Google Play.

## [0.6.37] - 2026-08-15

### Changed

- The Telegram `Build Info` link of an Android build now opens
  `<PRODUCT_NAME>_BUILD_INFO.txt` directly instead of the Google Drive folder
  that holds the APK/AAB and that file. iOS produces no such file, so its
  `Build Info` line still links the Drive build folder.

### Removed

- The `Scripting Define Symbols` block is gone from the Telegram message on
  both Android and iOS, along with the metadata plumbing that fed it. The
  `SCRIPTING_DEFINE_SYMBOLS` parameter still applies to the build itself.

## [0.6.36] - 2026-08-14

### Fixed

- The AppLovin Swift Package cleanup no longer aborts the iOS build with
  `undefined method 'packae_product_dependencies'`. The Ruby program was
  embedded as base64 in both pipelines and the two copies had drifted by one
  character; the shared graph held the broken copy, which 0.6.30 started using
  for connected-device builds.
- The failure message on an iOS run said `Unity Android build failed.`

### Changed

- The AppLovin cleanup program now lives in
  `resources/com/pearz/ci/remove-applovin-spm.rb` and is loaded with
  `libraryResource`, so there is one readable copy instead of two base64 blobs
  that cannot be diffed by eye.

## [0.6.35] - 2026-08-14

### Fixed

- `pearzUnityIosPipeline()` derives its webhook branch filter from the job's
  configured `GIT_BRANCH` default instead of the current run's value. Running
  the job once with a different branch no longer rewrites the branch the
  webhook listens on. The shared graph already worked this way.

## [0.6.34] - 2026-08-14

### Removed

- `BUILD_CONFIGURATION` (and its legacy `BUILD_TYPE` fallback). It never
  affected the built player: development builds are controlled by
  `UNITY_DEVELOPMENT_BUILD` and `SCRIPT_DEBUGGING`, while `BUILD_CONFIGURATION`
  only labelled the Android `build-metadata.json` and a few log lines, and iOS
  and Windows ignored it entirely. The `buildConfiguration` field is gone from
  `build-metadata.json`; nothing read it back.

## [0.6.33] - 2026-08-14

### Changed

- Telegram notification titles carry the build result, for example
  `ANDROID BUILD SUCCESS` or `IOS DEVICE BUILD FAILED`. Results other than
  success and failure keep their own name (`UNSTABLE`, `ABORTED`) instead of
  being reported as a failure.

## [0.6.32] - 2026-08-14

### Changed

- Telegram notifications drop the build-settings block: `Configuration`,
  `Xcode`, `Scripting Backend`, `Stripping Level`, `Orientation`, and `Unity`.
  These rarely change between builds and pushed the artifact links further down
  the message.

## [0.6.31] - 2026-08-14

### Added

- iOS IPA builds now send a Telegram notification; previously only Android and
  iOS connected-device builds were reported.

### Changed

- iOS Telegram notifications are rendered from the same message template as
  Android, so both platforms report version, product, branch, configuration,
  Unity version, artifact links, scripting define symbols, and the commit list
  in one layout. Rows without data for a platform are omitted, and the Android
  message is unchanged.
- iOS connected-device notifications no longer include Jenkins URLs or build-log
  links, matching the notification content decided in 0.6.22.

## [0.6.30] - 2026-08-14

### Changed

- The shared mobile stage graph now also runs iOS connected-device builds, so
  Android, iOS IPA, and iOS device runs of the same job declare one identical
  Jenkins Stage View layout; stages that do not apply are shown as skipped.
- `pearzUnityPipeline()` no longer routes `IOS_BUILD_TO_DEVICE=true` to
  `pearzUnityIosPipeline()`; that entry point remains available for a separate
  iOS-only Jenkins job.
- The shared pipeline picks its agent by platform: iOS builds require the
  `macAgentLabel` node (default `macos`), Android keeps the previous
  any-available-agent behaviour.

## [0.6.29] - 2026-08-14

### Fixed

- Use the CocoaPods-generated iOS workspace for device builds, so pod headers such as AppsFlyer are available to Xcode.

## [0.6.28] - 2026-08-14

### Fixed

- Pass the Xcode project directory, rather than its `project.pbxproj` file, to the AppLovin Swift Package cleanup.

## [0.6.27] - 2026-08-14

### Fixed

- Detect AppLovin Swift Package Manager references case-insensitively before removing them from iOS exports, including mediation packages generated by Unity.

## [0.6.26] - 2026-08-14

### Fixed

- Run the duplicate AppLovin Swift Package cleanup in the shared iOS release
  pipeline, before Xcode starts archiving the exported project.

## [0.6.25] - 2026-08-14

### Fixed

- The iOS AppLovin cleanup now removes the Swift package through Xcode project's
  dependency model instead of text matching, so it removes the duplicate SDK
  reference reliably.

## [0.6.24] - 2026-08-14

### Fixed

- Encoded the iOS AppLovin cleanup program before execution so Jenkins Groovy
  compiles the shared library without parsing Perl regular expressions.

## [0.6.23] - 2026-08-14

### Fixed

- Fixed the iOS AppLovin cleanup script so Jenkins can compile the shared
  pipeline before starting a build.

## [0.6.22] - 2026-08-14

### Fixed

- `pearzUnityPipeline()` routes iOS connected-device builds to
  `pearzUnityIosPipeline()` instead of the shared Android/iOS release graph.
- iOS exports remove a duplicate AppLovin Swift Package Manager reference when
  AppLovin is already installed through CocoaPods, preventing Xcode's
  `Multiple commands produce AppLovinSDK.framework` build failure.

### Changed

- Telegram build notifications now link Build Info to the Google Drive artifact
  folder and omit Jenkins URLs, timings, Drive-root links, and Jenkins logs.

## [0.6.21] - 2026-08-14

### Added

- AAB builds can use optional `RELEASE_BUILD_NUMBER` to share the tested APK's
  version-named Drive folder and artifact filename without reusing the AAB
  Google Play version code.

## [0.6.20] - 2026-08-14

### Changed

- Android builds now verify, archive, and upload the existing
  `<PRODUCT_NAME>_BUILD_INFO.txt` file next to the APK/AAB. Google Drive puts
  each Android build in a version-named folder containing both files.

## [0.6.19] - 2026-08-14

### Changed

- Android APK output is retained in `Builds/Android` on the Jenkins agent.
  Each new APK build replaces the prior local APK, while Google Drive uploads
  remain versioned by Jenkins build number.

## [0.6.18] - 2026-08-14

### Changed

- `pearzUnityPipeline()` now uses one fixed Declarative stage graph for Android
  and iOS. Changing `BUILD_PLATFORM` skips irrelevant stages instead of
  replacing the Jenkins Stage View layout.

### Compatibility

- iOS device builds (`IOS_BUILD_TO_DEVICE=true`) remain available through the
  dedicated `pearzUnityIosPipeline()` entry point while the shared graph covers
  Android builds and signed iOS IPA exports.

## [0.6.17] - 2026-08-14

### Fixed

- Corrected the initial `v0.6.17` Declarative Pipeline syntax before release.

## [0.6.16] - 2026-08-14

### Changed

- The iOS Jenkins stage view now follows the Android release flow: parameters,
  Unity validation, artifact verification and archiving, rclone validation,
  Drive upload verification, public-link creation, and upload-log archiving
  are displayed as separate stages.

## [0.6.15] - 2026-08-14

### Fixed

- Added the missing Unity `.meta` file for `readUnityEditorVersion.groovy` so
  the Jenkins Shared Library asset is imported from the UPM package.

## [0.6.14] - 2026-08-14

### Changed

- Jenkins project checkout now uses the shared `github-ssh` credential instead
  of a per-job `GIT_CREDENTIALS_ID` parameter.
- Jenkins reads the Unity editor version from
  `ProjectSettings/ProjectVersion.txt` instead of a `UNITY_VERSION` parameter.
- Android and iOS builds now always use the bundle identifier from Unity
  Project Settings; the Jenkins `BUNDLE_IDENTIFIER` override is no longer used.

## [0.6.13] - 2026-08-13

### Added

- Windows 64-bit standalone player builds through `BUILD_PLATFORM=Windows`,
  including Jenkins artifact archiving and Telegram notifications.
- Android App Bundle builds now use a persistent, per-job version-code counter
  beginning at `1`, independent of APK test-build numbers.

### Changed

- Telegram build titles now identify the selected platform, such as Android,
  iOS device, or Windows.

## [0.6.11] - 2026-08-13

### Added

- iOS device-test builds can compile unsigned, sign directly with an installed
  development profile, and install to the selected connected iPhone.

### Fixed

- Personal Team device builds now remove the Unity IAP capability only for the
  device-test path, while keeping normal IPA exports unchanged.
- Device installs now locate the generated app bundle by its actual product
  name and preserve the UnityFramework bundle identifier.

## [0.6.10] - 2026-08-13

### Added

- iOS builds can now target a connected device through `IOS_BUILD_TO_DEVICE`
  and `IOS_DEVICE_UDID`, building and installing the app without IPA export.

### Fixed

- Added missing Unity `.meta` files for the Jenkins and tooling folders so
  Git-installed packages no longer emit import warnings.

## [0.6.9] - 2026-08-13

### Added

- Added the optional `CLEAN_WORKSPACE` build parameter. When enabled, it
  removes the job workspace before checkout so the build starts from a fresh
  project state.
- Added the optional `SEND_NOTIFICATIONS` build parameter. It defaults to
  enabled and can suppress all post-build notification platforms for one run.

## [0.6.8] - 2026-08-12

### Changed

- Android signing now defaults to
  `Config/<BundleIdentifier>.keystore` when `KEYSTORE_PATH` is not provided,
  while retaining explicit path overrides for existing Jenkins jobs.

## [0.6.7] - 2026-08-12

### Fixed

- Fixed the PearzCI release Telegram workflow YAML so release tags can run it.

## [0.6.6] - 2026-08-12

### Added

- Added a GitHub Actions workflow that notifies the developer Telegram group
  when an exact PearzCI release tag is pushed.

## [0.6.5] - 2026-08-11

### Added

- Added `pearzUnityPipeline`, which selects the Android or iOS build pipeline
  from the Jenkins `BUILD_PLATFORM` parameter.

## [0.6.4] - 2026-08-11

### Changed

- Telegram notifications now use HTML formatting with safely escaped Jenkins
  values and a more readable default template.

## [0.6.3] - 2026-08-11

### Fixed

- Telegram commit summaries now preserve multi-line commit bodies on one line,
  joining non-empty lines with ` • `.

## [0.6.2] - 2026-08-11

### Fixed

- Android builds now expose the Jenkins build number in Unity as
  `<APP_VERSION>-<BUILD_NUMBER>` (for example `1.0.0-67`).

## [0.6.1] - 2026-08-11

### Added

- Android builds now embed the Jenkins `BUILD_NUMBER` automatically: it is the
  Android version code and is included in the Unity-visible app version (for
  example `1.0.0 (CI 67)`).

## [0.6.0] - 2026-08-10

### Added

- Added `BuildIOS`, a Unity batch-mode entry point that exports an iOS Xcode project.
- Added `pearzUnityIosPipeline`, a macOS-only Jenkins pipeline that archives, signs, exports, archives, and uploads IPA artifacts.
- Added iOS Jenkins, Xcode signing, and macOS agent setup documentation.

### Changed

- Added `ios` to the package keywords.

## [0.5.5] - 2026-08-10

### Fixed

- Telegram commit collection now uses the current Jenkins checkout changelog when no previous-build baseline is available, including the first build after an upgrade.

## [0.5.4] - 2026-08-10

### Fixed

- Telegram commit collection now uses whitelisted Jenkins build variables instead of raw build APIs, and persists the full HEAD commit for the next build baseline.

## [0.5.3] - 2026-08-10

### Added

- Added the telegramMaxCommits pipeline option, defaulting to 10.
- Jenkins logs now report the Telegram commit baseline source and commit counts.

### Fixed

- Telegram commit changes now fall back to the previous successful Jenkins
  build's Git metadata when the Git plugin does not expose its previous-commit
  environment variable. The notification lists each commit on its own line.

## [0.5.2] - 2026-08-04

### Fixed

- The webhook branch filter is built from the **default** value of the
  `GIT_BRANCH` job parameter instead of the value used by the current run.
  Running **Build with Parameters** with a different branch silently
  repointed the job's webhook filter at that branch, so the job stopped
  reacting to its configured branch until the next webhook build changed it
  back. Checkout still uses the current run's value, so building another
  branch manually works exactly as before.

### Added

- A warning in the build log when the ref reported by the webhook does not
  match the branch being checked out. This does not stop the build; it makes a
  mispointed trigger filter visible.

## [0.5.1] - 2026-08-04

### Fixed

- The Telegram commit list is measured from the previous **successful** build
  instead of the previous build of any result. Jenkins records a build's
  commit at checkout, so a build cancelled by `abortPrevious` or one that
  failed already advanced `GIT_PREVIOUS_COMMIT`. The build that then ran to
  completion reported "No new commits since the previous build" even though it
  was the build that produced the artifact.

## [0.5.0] - 2026-08-04

### Added

- Failed, aborted, and unstable builds now send a Telegram notification. The
  message is built in the pipeline's `post` block instead of a final stage,
  which was skipped precisely when a build broke.
- Unity writes `build-metadata.json` for failed builds as well, recording the
  error message in a new `errorMessage` field.
- `{{ERROR_SECTION}}` template placeholder showing the Unity error message.

### Changed

- `{{RESULT}}` now reports the Jenkins build result instead of Unity's. A
  build could previously produce a valid APK, fail while uploading to Google
  Drive, and still be reported as a success.
- Build metadata is read on demand, so a build that fails before the
  `Read Build Metadata` stage still reports Unity's own values.
- `build-metadata.json` uses `schemaVersion` 2.

### Fixed

- A build failing before the `Prepare Build Variables` stage no longer reports
  a nonsensical total duration derived from an unset start time.
- A Telegram delivery failure no longer fails the build. The error is printed
  to the Jenkins console and an otherwise successful build is marked
  `UNSTABLE`.

## [0.4.10] - 2026-08-04

### Added

- `tools/bump-version.ps1` sets `package.json` and the new
  `resources/com/pearz/ci/version.txt` together, so the version reported in
  Telegram can no longer drift from the released package version.
- Configurable `buildsToKeep` and `artifactBuildsToKeep` pipeline options.

### Changed

- The pipeline reads its version from a shared-library resource instead of a
  hard-coded string.
- Jenkins now discards builds beyond the last 30, and artifacts beyond the
  last 10 builds. Previously every archived APK or AAB was kept forever.
- The Telegram commit list is capped at the 20 most recent commits followed by
  a count of the remaining ones.
- Build artifacts are no longer archived more than once. The post-build step
  archives only `build-metadata.json`, `unity-build.log`, and `upload.log`,
  which still captures diagnostics when a build fails without re-transferring
  the APK or AAB from the agent.

### Fixed

- Telegram notifications are truncated to the 4096-character API limit. A long
  gap between builds could previously produce an oversized message that
  Telegram rejected, losing the whole notification.

## [0.4.9] - 2026-08-03

### Fixed

- Corrected Groovy URL regex escaping so the shared pipeline compiles on Jenkins
  when loading the `upm` library.

## [0.4.8] - 2026-08-03

### Changed

- Generic Webhook Trigger authentication now uses the Jenkins Secret text
  credential `pearz-github-webhook`, allowing GitHub webhooks to reach secured
  Jenkins controllers without anonymous access.
- Jenkins pipeline and bootstrap configuration stay synchronized with the
  credential-backed webhook token.

## [0.4.7] - 2026-08-03

### Added

- One-time Jenkins Script Console bootstrap configures Generic Webhook
  Triggers for all matching Pipeline jobs and filters shared GitHub webhooks
  by repository and branch.
- Jenkins jobs missing repository or branch defaults are reported for separate
  handling instead of being modified.

### Changed

- The Jenkins setup documentation now uses the shared Generic Webhook Trigger
  endpoint and preserves unrelated job triggers during bootstrap.

## [0.4.6] - 2026-08-03

### Added

- GitHub webhook filtering by repository and configured job branch.
- Manual parameterized builds cancel an in-progress build and restart with the
  latest parameters.

### Changed

- GitHub push triggers now use Generic Webhook Trigger instead of unconditional
  `githubPush()` triggering.

## [0.4.5] - 2026-08-01

### Added

- Telegram build notifications now display the PearzCI shared-library version.

## [0.4.4] - 2026-08-01

### Changed

- Telegram build notifications now list every commit since the previous
  Jenkins build instead of only the current commit.

## [0.4.3] - 2026-08-01

### Changed

- New GitHub pushes abort an in-progress build and use a short debounce period
  before Jenkins starts the replacement build.
- The reusable pipeline registers a GitHub push trigger directly.

## [0.4.2] - 2026-07-27

### Added

- A permanent `upm` release branch for one-click Git package updates from the
  Unity Package Manager.

### Changed

- UPM installation documentation now follows `#upm`, while immutable release
  tags remain available for rollback and Jenkins Shared Library pinning.
- The legacy `codex/telegram-build-metadata` branch is advanced to this release
  so existing test installations can update without being removed.

## [0.4.1] - 2026-07-27

### Added

- A shared `telegram-message-template.txt` resource controls the Telegram
  notification layout for every Jenkins job using PearzCI.
- Template placeholders support moving fields, changing labels, and inserting
  literal separators without adding files to individual Unity projects.

### Changed

- Lines containing unavailable placeholder values are omitted automatically,
  preserving optional build metadata behavior.

## [0.4.0] - 2026-07-27

### Added

- Unity now writes optional Android build metadata to
  `Builds/Android/build-metadata.json`.
- Telegram notifications include real build settings, stage timings, file
  sizes, Drive links, Google Play URL, changes, and Jenkins log links when
  those values exist.
- `mapping.txt`, Unity build logs, and rclone upload logs are collected and
  archived when available.

### Changed

- Jenkins constructs the Telegram message from Unity metadata instead of
  relying on environment variables written by the Unity child process.
- Metadata parsing now works without Jenkins Script Approval or an additional
  Pipeline utility plugin.
- Optional metadata, mapping files, folder links, and log files no longer
  prevent a successful main artifact build or notification.

## [0.3.0] - 2026-07-26

### Added

- Native Jenkins pipeline support for Windows and macOS agents.
- macOS Unity Hub discovery using the standard
  `/Applications/Unity/Hub/Editor` location.
- POSIX shell Telegram notifications using the built-in macOS `curl`.
- Configurable platform-specific Unity Hub and rclone paths.

### Changed

- Build paths now use portable separators accepted by Unity and Jenkins.
- Git, Unity, rclone, upload, verification, public-link, and cleanup stages
  automatically select Windows Batch or macOS shell commands.
- Unity command-line builds explicitly select the Android build target.
- Artifact verification and build-directory cleanup use Jenkins
  cross-platform steps.
- Shared Library setup now excludes PearzCI changes from job changesets so
  Poll SCM only triggers for game repository changes.

## [0.2.2] - 2026-07-26

### Changed

- Jenkins job parameters are now owned entirely by **Configure > Save**.
- PearzCI no longer creates or overwrites job parameters during a build.
- Every project can use the same two-line Pipeline script and provide its
  repository, branch, Unity version, Telegram targets, and other build values
  through Jenkins parameters.

## [0.2.1] - 2026-07-26

### Changed

- Jenkins jobs can store the game repository, branch, and credential settings
  directly in Jenkins; game repositories no longer need a `Jenkinsfile`.
- The shared pipeline explicitly checks out the configured game repository and
  its recursive submodules.
- Telegram targets can be read from a Jenkins Secret text credential for
  automatic webhook builds.

## [0.2.0] - 2026-07-26

### Added

- Reusable `pearzUnityAndroidPipeline` Jenkins Shared Library entry point.
- Two-line `Jenkinsfile.example` for new Unity projects.
- Shared Telegram notification resource.
- Reusable APK and Android App Bundle pipeline handling.

## [0.1.0] - 2026-07-26

### Added

- Android build entry point `Pearz.CI.BuildEntry.BuildAndroid`.
- Environment-based build configuration.
- APK and AAB output support.
- Android signing configuration.
- Architecture, IL2CPP, stripping, and minification overrides.
- Batch-mode exit codes suitable for Jenkins.
