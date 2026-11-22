# Joining newer or older servers

Minecraft's wire protocol is version-specific: a 1.21.1 client cannot talk to a
1.20.1 server without translation. Carbon does **not** pretend otherwise. The
cross-version path uses **ViaProxy**, a standalone, purpose-built protocol
translator (GPLv3), as a local bridge:

```
Minecraft 1.21.1 (Carbon)  ->  127.0.0.1:25568 (ViaProxy)  ->  target:25565 (any version)
```

## Automatic routing

For a `--quickPlayMultiplayer host:port` target, the launcher status-pings the
server before handoff. If the advertised version does not match the client, or
the server uses a custom MOTD instead of a version string, Carbon starts
ViaProxy and points the game at `127.0.0.1:25568`. No per-server config is
needed. If the status response has no numeric version, Carbon uses `1.21.11` as
the modern backend target; this is a heuristic for public servers that hide
their version, and `--bridge-server` can override it.

When `--login` has produced a saved Microsoft session, Carbon also writes that
session into ViaProxy's account store at index 0, so online-mode backend servers
work without a separate ViaProxy account setup. Existing ViaProxy accounts are
preserved.

## Launcher flags

```
--bridge-server host:port   Force this server through the local translator
--bridge-port 25568         Port ViaProxy listens on (default 25568)
--bridge-dir bridge         Where ViaProxy.jar, config and logs live
--bridge-account            Use an account configured in ViaProxy
--sync-server host:port     Probe this server's mod list and reconcile before launch
```

The launcher:

1. Downloads ViaProxy once if needed (about 47 MB), preferring the standard
   Java jar — the `+java8` build crashes on Java 21.
2. Starts ViaProxy with `--target-address`, `--target-version`, and either
   `ACCOUNT` (a Microsoft session is available) or `NONE` (offline fallback).
3. Adds `--quickPlayMultiplayer 127.0.0.1:<bridge-port>` to the game arguments
   so the client connects automatically.
4. Stops the bridge when the game exits.

## Authentication limitation

Without a Microsoft session, `NONE` connects to the backend in offline mode;
online-mode servers will reject that session. Launch with `--login` (the normal
plug-and-play path) to reuse the saved Carbon session through ViaProxy. If no
Carbon session is available, configure an account once with
`java -jar bridge/ViaProxy.jar` and use `--bridge-account`.

## Server mod reconciliation

`--sync-server` uses a status ping. The
vanilla status packet does not contain a mod list. Some modded servers publish
one in `modinfo`, `mods` or `forgeData.mods`; only then will Fiber remove
local mods that are not required. Otherwise it reports the list as unverified
and only proposes installs it can resolve on Modrinth. A mod id is not always a
Modrinth project id, so unresolved mods are reported rather than guessed.
