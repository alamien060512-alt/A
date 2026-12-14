# Naming

**Working title:** Local AI Studio. It's a placeholder, kept until you pick a name.

## How to rename

Edit one line in `gradle.properties`:

```properties
studio.appName=Your Name Here
```

This sets the Android launcher label (`resValue app_name`) and `AppBrand.NAME`,
which the sidebar, drawer and Home screen use. A test (`CoreModelTest`) checks
that the two match.

Before the first public release, also decide on `studio.applicationId`. It's
currently the neutral `dev.localstudio.app`. Once the app is on the Play Store,
this id can't change.

## Why not keep "Local AI Studio"

"AI Studio" is already used by Google AI Studio, and "LM Studio" is a well-known
local-model desktop app. A store listing with this name would be easy to
confuse with both and hard to find in search.

## Options

Any name you pick still needs a trademark and Play Store search before you
commit to it. Nothing below has been checked.

| Name | Idea | Notes |
|---|---|---|
| **Kiln** | Where raw material gets fired into something finished; it runs hot, locally | Short, ownable, fits the build/agent angle |
| **Hearth** | AI that lives at home, on your device | Warm; leans on the privacy story more than coding |
| **Lathe** | A precision tool that shapes work | Developer feel; less obvious for chat and multimodal |
| **Offgrid** | Works with no connection | Says "offline" plainly; can sound like it never goes online (LAN/cloud is opt-in) |
| **Tessera** | A single tile in a mosaic: one device, many capabilities | Elegant, but abstract |
| **Bench** | Your workbench | Very generic, so hard to trademark |
| **Pocket Forge** | A forge you carry | Descriptive; "Forge" is a crowded word in dev tools |
| **Slate** | A tablet, a clean surface | Tablet-first fit; many existing uses |
| **Cinder** | Small, hot, self-contained | Note: Cinder is also a C++ creative-coding library |
| **Atelier** | A studio where work is made | Keeps the "studio" idea without the collision |

Shortlist, if you want one: **Kiln**, **Hearth**, **Atelier**.
