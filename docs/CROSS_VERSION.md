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
their version, and `--bridge-server` can override it. If the status ping is
unreachable, Carbon does not guess a different protocol and joins the address
directly; use `--bridge-server` to force translation in that case.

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
   `--auth-method ACCOUNT --minecraft-account-index 0` (the saved Microsoft
   session is provisioned at index 0) or no account flags (offline fallback).
   The explicit `ACCOUNT` flags are required; relying on ViaProxy's default
   does not authenticate the backend join.
3. Adds `--quickPlayMultiplayer 127.0.0.1:<bridge-port>` to the game arguments
   so the client connects automatically.
4. Stops the bridge when the game exits.

## Authentication limitation

Without a Microsoft session, ViaProxy connects to the backend in offline mode;
online-mode servers will reject that session. Launch with `--login` (the normal
plug-and-play path) to reuse the saved Carbon session through ViaProxy. If no
Carbon session is available, configure an account once with
`java -jar bridge/ViaProxy.jar` and use `--bridge-account`.

## Scope and verification

ViaProxy is a standalone protocol translator. Carbon does **not** translate
packets natively, and this path does not claim Fabric API or NeoForge FML
parity. Modded backend servers still depend on Fiber's minimal handshake
emulation and may disconnect for server-side/mod-data reasons after
configuration finishes.

Live verification used a custom-version public server: the launcher routed
through ViaProxy, authenticated the backend with the saved `evan5853_yt`
Microsoft session, translated `1.21.1 -> 1.21.11`, and the client remained
connected after `Configuration stage: FINISH`.

## Server mod reconciliation

`--sync-server` uses a status ping. The
vanilla status packet does not contain a mod list. Some modded servers publish
one in `modinfo`, `mods` or `forgeData.mods`; only then will Fiber remove
local mods that are not required. Otherwise it reports the list as unverified
and only proposes installs it can resolve on Modrinth. A mod id is not always a
Modrinth project id, so unresolved mods are reported rather than guessed.
