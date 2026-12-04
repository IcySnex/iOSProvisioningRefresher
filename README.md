# iOS Provisioning Refresher

A JetBrains **Rider** plugin that keeps free Apple ID (Personal Team) provisioning profiles
alive automatically, so deploying to a physical iOS device never dies again with:

```
error Could not find any available provisioning profiles for YourApp on iOS.
```

Free Apple ID development profiles expire **every 7 days**. The usual fix is opening Xcode,
running a throwaway skeleton app with the same bundle id, and rebuilding — every single week.
This plugin does exactly that, headlessly and only when needed, right before your normal
Run/Debug launch.

## How it works

The plugin registers a standard *Before Launch* task (visible in
Run → Edit Configurations → Before launch) and attaches it to your run configurations
automatically. On every Run/Debug it does this:

1. **Find the iOS target** – scans the solution for `*.csproj` with an `-ios` target
   framework and reads the bundle identifier from `<ApplicationId>` (or `Info.plist`).
2. **Check the profile** – reads the matching `.mobileprovision` from
   `~/Library/MobileDevice/Provisioning Profiles/` and parses its embedded plist
   (UUID, expiration date, registered devices). *This is the fast path: a few
   milliseconds, no subprocesses.* If the profile is fine, the launch proceeds
   immediately.
3. **Re-sign when needed** – if the profile is missing, expired, expires within
   **24 hours**, or a connected device is not covered by it, the plugin generates a
   minimal skeleton Xcode project (bundled with the plugin, created once under
   `~/Library/Application Support/iOSProvisioningRefresher/`) and runs:

   ```
   xcodebuild -project SkeletonApp.xcodeproj -scheme SkeletonApp \
     -destination generic/platform=iOS \
     CODE_SIGN_STYLE=Automatic PRODUCT_BUNDLE_IDENTIFIER=<your.bundle.id> \
     -allowProvisioningUpdates -allowProvisioningDeviceRegistration build
   ```

   This is precisely what Xcode's automatic signing does — it registers the App ID if
   needed and issues a fresh development profile. Expired profiles are moved aside so
   MSBuild can never pick a stale one.

## Status reporting (no custom UI)

There is deliberately no tool window or custom UI. Status goes through standard IDE
surfaces:

- **Notifications** (balloon): `Provisioning profile refreshed (expires …)` on success, a
  warning when a refresh failed but the current profile is still usable, and an error
  (launch cancelled) when there is no valid profile at all. Failure notifications link to
  the full `xcodebuild` log.
- **`idea.log`** (Help → Show Log): every check and decision is logged with profile UUIDs
  and expiry dates.
- **`xcodebuild` logs** are kept under
  `~/Library/Application Support/iOSProvisioningRefresher/logs/`.

## Install

```bash
./gradlew buildPlugin        # produces build/distributions/iOSProvisioningRefresher-<version>.zip
```

Then in Rider: Settings → Plugins → ⚙ → *Install Plugin from Disk…* and pick the zip.
For development, `./gradlew runIde` starts a sandboxed Rider with the plugin installed.

## Optional configuration

Everything works with zero configuration. For exotic setups, drop a
`.iosprovisioningrefresher.properties` into the project root:

```properties
# Force a bundle id instead of autodetection
bundleId=com.tintelo.app

# Refresh when less than this much lifetime remains (default: 24)
thresholdHours=24

# Force a development team instead of the one from existing profiles
developmentTeam=ABCDE12345

# Reuse your own skeleton Xcode project instead of the bundled one
xcodeProjectPath=/path/to/YourSkeleton.xcodeproj
```

## Notes & rules

- **Simulator runs do nothing.** When Rider's device selector points at a simulator,
  the plugin returns immediately - no file scans, no processes.
- **Only the selected physical device is relevant.** When the toolbar selector points at
  a real iPhone/iPad, only that device is checked against the profile and, if needed,
  registered. Paired Apple TVs, Watches, other phones and simulators are ignored - they
  can never appear in an iOS app's provisioning profile and never consume device slots.
- **No physical device connected?** Nothing is refreshed (there is nothing to deploy to;
  the check runs again on the next device launch).
- **Refresh only when required:** profile missing, expired, expiring within 24 hours, or
  the selected device is not covered. Otherwise the fast path costs a few milliseconds of
  file reads and zero subprocesses.
- **Legacy devices (iOS 15/16)**: Xcode 27's device stack supports iOS 17+ only, so the
  plugin automatically uses a side-by-side Xcode ≤ 26 (auto-detected in `/Applications`)
  to register older devices like an iPhone SE 1st gen. The .NET legacy installer can
  deploy to them once the profile covers them. Override the choice with `developmentTeam`
  / `xcodeProjectPath` if needed.
- Free accounts allow **3 installed apps** and **10 App ID registrations per rolling
  7 days**. With this plugin you refresh roughly once a week per app - well within limits.
- Xcode must be installed and signed in to your Apple ID at least once
  (`xcodebuild -allowProvisioningUpdates` reuses Xcode's account session).
- If you ever move to a **paid** Apple Developer Program membership, profiles last a year
  and this plugin simply stays out of the way (checks pass, nothing is ever refreshed).
- The plugin is macOS-only; on other platforms it disables itself.
- Rider's device-selection API is internal to the IDE; if it ever changes, the plugin
  falls back to enumerating connected devices via `xcrun devicectl` and keeps working.
- If you remove the task from the "Before launch" list it will be re-attached when the
  project is reopened. To keep it out of the way permanently, *disable* (uncheck) it
  instead of removing it.

## Development

```bash
./gradlew test          # unit tests (profile parsing, policy, target detection)
./gradlew buildPlugin   # build the distributable zip
./gradlew runIde        # sandboxed Rider with the plugin
./gradlew verifyPlugin  # compatibility checks
```

Architecture (all in `src/main/kotlin/com/iosprovisioningrefresher/`):

| File | Purpose |
| --- | --- |
| `ProvisioningRefreshBeforeRunTaskProvider` | Before-launch hook, reporting, launch cancel/continue decisions |
| `ProvisioningRefreshBeforeRunTask` | The task (enabled by default so the platform auto-attaches it) |
| `BeforeRunTaskInjector` | Attaches the task to run configurations that predate the plugin |
| `RiderDeviceSelection` | Reads the toolbar-selected device (simulator vs physical, UDID) with graceful fallback |
| `ProvisioningRefresherService` | Orchestration, caches, failure cooldowns |
| `ProvisioningPolicy` | Pure decision logic: when is a re-sign needed? |
| `MobileProvisionProfile` | Parses `.mobileprovision` blobs (no subprocess) |
| `ProvisioningProfileStore` | Reads/moves profiles in `~/Library/MobileDevice/Provisioning Profiles` |
| `IosAppTargetScanner` | Finds iOS `.csproj` targets and their bundle ids |
| `SkeletonProject` | Generates and builds the skeleton Xcode project |
| `DeviceEnumerator` | Connected device UDIDs via `xcrun devicectl` (briefly cached) |
| `RefresherOverrides` | Optional `.iosprovisioningrefresher.properties` |
| `Shell` | Thin `xcodebuild`/`xcrun` process runner |

## License

MIT
