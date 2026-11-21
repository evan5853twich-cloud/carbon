# `carbon-module.json`

Native Carbon modules carry this file at the root of their jar.

```json
{
  "id": "my-module",
  "name": "My Module",
  "version": "1.0.0",
  "description": "What it does",
  "authors": ["you"],
  "environment": "universal",
  "gameVersions": ["1.20.1", "1.21.1", "1.21.11"],
  "main": "com.example.MyModule",
  "hotSwappable": true,
  "requiresWorldReload": false,
  "depends": [
    { "id": "carbon-hotwire", "version": ">=0.1.0", "optional": true, "ordering": "BEFORE" }
  ],
  "mixins": ["my-module.mixins.json"],
  "entrypoints": {
    "main": "com.example.MyModule",
    "client": "com.example.MyClientModule"
  }
}
```

## Fields

| Field | Type | Default | Notes |
| --- | --- | --- | --- |
| `id` | string | required | Lowercase letters, digits, `_` and `-` only |
| `name` | string | `id` | Display name |
| `version` | string | `0.0.0` | Compared with Carbon `VersionRange` |
| `description` | string | `""` | |
| `authors` | string or array | `[]` | |
| `environment` | `client`, `server`, `universal` | `universal` | Wrong-side phases are skipped |
| `gameVersions` | string or array | `*` | Array becomes an OR of ranges |
| `main` | string | — | Shortcut for `entrypoints.main` |
| `entrypoints` | object | `{}` | Phase name -> class name; `main` is the fallback |
| `depends` | array | `[]` | Strings or objects with `id`, `version`, `optional`, `ordering` |
| `mixins` | array | `[]` | Config names, reserved for the hook layer |
| `hotSwappable` | boolean | `true` | If false, Hotwire queues a restart |
| `requiresWorldReload` | boolean | `false` | If true, Hotwire asks before switching |

## Version ranges

`*`, `1.21.1`, `1.21.x`, `>=1.20.1`, `<1.22`, `>=1.20.1 <1.22`, `1.20.1 || 1.21.1`.

## Entrypoint

```java
public final class MyModule implements CarbonModule {
    @Override
    public void onInit(ModuleContext context) {
        context.logger().info("Hello from " + context.gameVersion());
    }
}
```

Override only the phases you need. Return `false` from `canDisableLive()` if your module cannot be cleanly detached.

## Foreign descriptors

Fabric and NeoForge jars do **not** need a `carbon-module.json`. `fabric.mod.json` and `META-INF/neoforge.mods.toml` are first-class inputs; see [COMPATIBILITY.md](COMPATIBILITY.md).
