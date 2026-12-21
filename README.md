# Nightlight Mobile: the Nightlight app for Android and iOS

**The companion app for [Nightlight](https://github.com/sauso/nightlight), your private, self-hosted baby monitor.**

It opens your own Nightlight server inside an app and adds the things a browser tab can't do: keep listening with the screen off, find your server on your home Wi-Fi, and remember the servers you use. No Nightlight cloud account and no subscription.

[Nightlight server](https://github.com/sauso/nightlight) · [Install](#install) · [Documentation](#documentation) · [Report an issue](https://github.com/sauso/nightlight/issues)

> **Important:** Nightlight is a convenience tool, **not a safety or medical device**. Streams and alerts can fail. It must never replace adult supervision.

## What the app adds

- **Listening with the screen off.** Audio keeps playing while the app is in the background or the phone is locked.
- **Look for my Nightlight.** On the first screen, tap the button and the app lists the Nightlight servers on your Wi-Fi, so you rarely need to type an address. Nothing is saved until you tap **Connect**. Android and iOS.
- **A second address for the same server.** A saved server can also have a secure address (a Tailscale address, or your own `https` domain) for use away from home. The app keeps them together and tells you when a server's address has changed. [How it works](docs/finding-your-server.md).
- **Alerts on your phone.** Optional, and Android only for now. Delivery uses your own free Firebase project, so there is nothing to share with anyone else. [Set it up](docs/push-notifications.md). Pushover, ntfy and Gotify also work, and they suit iPhone. [Notifications guide](https://github.com/sauso/nightlight/blob/main/docs/notifications.md).
- **Android TV, Google TV and Fire TV.** The same APK installs and opens on a TV, and the setup screens work with a remote.

The app doesn't contain the Nightlight interface. It loads it **live from your own server**, so a server update reaches the app without reinstalling it.

## Install

You need a running [Nightlight server](https://github.com/sauso/nightlight#quick-start) first. The apps aren't in an app store; both come from the [Releases](https://github.com/sauso/nightlight-mobile/releases) page.

**Android**

1. Download `nightlight-<version>.apk` from the latest release on your phone.
2. Open it and allow installs from that source when Android asks.
3. On a TV, install the same file with `adb install`.

**iPhone**

1. Download `nightlight-<version>-unsigned.ipa` from the latest release.
2. Install it with a sideloading tool such as AltStore or Sideloadly, signed with a free Apple ID. There is no App Store or TestFlight build, because that needs a paid Apple Developer account.

**First launch.** Tap **Look for my Nightlight** and pick your server, or type its address (for example `http://192.168.1.20:4000`). If nothing is found, your server may be on Docker's default bridge network, or your phone on a different network from it. The [networking guide](https://github.com/sauso/nightlight/blob/main/docs/networking.md#finding-your-server-automatically) says which setups can be found, and typing the address always works.

## Good to know

- **A found server opens at its `http://` home address.** That is a different address from an `https` one you may use away from home, so the app asks you to sign in again there. A Tailscale address shares your sign-in; your own domain does not.
- **Only private home addresses are listed** (10.x.x.x, 172.16 to 172.31.x.x, 192.168.x.x). A network on another range, or an IPv6-only one, needs the typed address.
- **On iPhone, the Local Network permission must be on**, or the search and typed home addresses won't work. [Details](docs/finding-your-server.md#look-for-my-nightlight-ios).
- **The first screens and the phone's own prompts follow your phone's language** (English, with a French machine draft); the Nightlight web app after them follows the app's own language setting, so the two can differ. [Details](docs/platforms.md#language).
- **What is untested.** There is no automated test harness on a real phone, so the parts that need a device (push notifications above all, and Android TV on anything but one TV) are checked by installing each build. The docs say where.

## Documentation

- [Finding your server, saved servers and address changes](docs/finding-your-server.md): how the search, the two-address handling and the sign-in sharing work, on Android and iOS.
- [Push notifications with Firebase](docs/push-notifications.md)
- [Platforms: Android, Android TV and iOS](docs/platforms.md)
- [Icons, splash screens and fonts](docs/branding.md)
- [Changelog](CHANGELOG.md)
- The server's [guide to the mobile apps](https://github.com/sauso/nightlight/blob/main/docs/mobile.md)

## How releases are made

Pushing a `v*` tag builds the signed APK and the unsigned IPA in GitHub Actions and attaches both to the release. Nothing is built on a developer's machine.

## Help make Nightlight better

Found a bug or have an idea? Please use the main project: [open an issue](https://github.com/sauso/nightlight/issues). Don't post private video, passwords or tokens in a public report.

Nightlight Mobile is MIT licensed. See [LICENSE](LICENSE).
