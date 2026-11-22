# Joining newer or older servers

Minecraft's wire protocol is version-specific: a 1.21.1 client cannot talk to a
1.20.1 server without translation. Carbon does **not** pretend otherwise. The
cross-version path uses **ViaProxy**, a standalone, purpose-built protocol
translator (GPLv3), as a local bridge:

```
Minecraft 1.21.1 (Carbon)  ->  127.0.0.1:25568 (ViaProxy)  ->  target:25565 (any version)
```

## Launcher flags

```
--bridge-server host:port   Join this server through the local translator
--bridge-port 25568         Port ViaProxy listens on (default 25568)
--bridge-dir bridge         Where ViaProxy.jar, config and logs live
--bridge-account            Use a Microsoft account configured in ViaProxy
--sync-server host:port     Probe this server's mod list and reconcile before launch
```

The launcher:

1. Status-pings the target to discover its version.
2. Downloads ViaProxy once if needed (about 47 MB), preferring the standard
   Java jar — the `+java8` build crashes on Java 21.
3. Starts ViaProxy with `--target-address`, `--target-version` and
   `--auth-method NONE` (or `ACCOUNT` with `--bridge-account`).
4. Adds `--quickPlayMultiplayer 127.0.0.1:<bridge-port>` to the game arguments
   so the client connects automatically.
5. Stops the bridge when the game exits.

## Authentication limitation

With `NONE`, the proxy connects to the backend in offline mode. Offline-mode
servers work; online-mode servers (Hypixel and most public servers) will reject
the session. To use an online-mode server through the bridge:

1. Run `setup-bridge-account.bat` on Windows (or
   `java -jar bridge/ViaProxy.jar` elsewhere) and add your Microsoft account in
   ViaProxy's **Accounts** tab once.
2. Launch Carbon with `--bridge-account`.

## Server mod reconciliation

`--sync-server` (or the **Server sync** tab in game) uses a status ping. The
vanilla status packet does not contain a mod list. Some modded servers publish
one in `modinfo`, `mods` or `forgeData.mods`; only then will Hotwire remove
local mods that are not required. Otherwise it reports the list as unverified
and only proposes installs it can resolve on Modrinth. A mod id is not always a
Modrinth project id, so unresolved mods are reported rather than guessed.
