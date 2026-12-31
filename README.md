# packwiz-installer
An installer for launching packwiz modpacks with MultiMC. You'll need [the bootstrapper](https://github.com/comp500/packwiz-installer-bootstrap/releases) to actually use this.

## Installation reliability

### If an update stops

The dialog explains what happened and what to do next. **Show details** expands
the technical information; **Hide details** collapses it. Review the details for
private URLs and local paths before sharing them.

- **Try again** retries the update after a download failure. It reloads the pack
  and rechecks installed files. You may be asked to confirm new optional choices again.
- **Skip update**, when available, lets the launcher continue without applying
  this update. A multiplayer server may require the newer version.
- **Close** stops this installer attempt. The launcher decides whether to keep
  starting the game. For errors without a retry button, fix the issue and relaunch.

### Recovery and maintenance

Pack files and the local manifest are staged under the installation root.
An exclusive `.packupdater/lock` protects against overlapping installs by
participating engines. An interrupted commit rolls back at the start of the
next run. Keep `.packupdater/transaction` intact for recovery. Approved MultiMC
changes are a separate write following a successful pack update.

If **Recovery is paused** appears, close Minecraft and the launcher, then
relaunch. Files that already match their backups are left in place. If a file
remains blocked, recovery tries the other files and keeps the journal for the
next launch. See the [recovery guide](https://jammersmurph.github.io/PackUpdater/docs/troubleshooting-and-recovery/#recover-after-an-interruption).

For a one-time check, put `verify` in `<pack-folder>/.packupdater/request`.
The installer compares against the current pack without installing payloads
or changing the manifest. `repair` forces a full check and applies the current
pack, including any updates. Both still require pack metadata. On success the
request is consumed. The normal cached startup path remains the default.

`.packupdater/last-update.properties` lists proposed or completed changes.
Edited files scheduled for replacement or deletion are copied to a
`local-<id>` directory under `.packupdater` before commit. Backups are retained
until manually removed. `.packupdater/support.properties` is a shareable
summary without paths, URLs or log contents.

The Java 8 `dev.packupdater.sync.InstallTransaction` source is also shipped by
the PackUpdater direct engine. Keep the two copies and journal format in sync.

## Desktop interface

The installer uses a dark purple Swing interface with PackUpdater logo branding and a fixed-size
progress window, expandable activity log, and searchable optional-mod selection.
The header and window title use the name from `pack.toml` once it loads.
Use `--title "My Modpack"` to override it, or `--no-gui` for the CLI.

Add an icon beside your hosted `pack.toml` to replace the default logo in
the updater header and window icon. This also works for local packs. Artwork
keeps its aspect ratio; missing, invalid, or oversized icons leave the default
logo unchanged. The bundled logo is square; pack artwork fits a square display
area without stretching. PNG, WebP, JPEG, GIF (first frame), and BMP are supported.
The updater checks for `icon.png`, `icon.webp`, `icon.jpg`, `icon.jpeg`, `icon.gif`,
and `icon.bmp` beside `pack.toml`. Exactly one must exist; multiple matches use
the default PackUpdater logo instead. Missing or invalid artwork also uses the default. The actual image
format is detected from its contents, so a WebP named `icon.png` also works.
Icons must be no larger than 1 MiB and 2048×2048 pixels. All remote artwork
lookups share a three-second deadline, and headless installs skip them.

### Safe local preview

With **JDK 17** installed (compatible with this project's Gradle 7.5 wrapper):

```sh
JAVA_HOME=/path/to/jdk-17 ./gradlew previewGui
```

This runs a simulated installation and provides buttons to preview optional mods
and download errors. It does not download mods or change an installation. Try
expanding the activity log, searching and toggling mods,
and using **Show details** to expand a plain-language error message. The preview closes
automatically when the simulated update finishes, just like the real installer;
Cancel closes it early. The normal installer still uses the bootstrapper.

### Bootstrapper compatibility check

`./gradlew bootstrapGuiTest` loads the final, shrunk installer JAR in an isolated
class loader, matching the bootstrapper rather than the development class path.
It verifies the packaged update classes even without a display. With a display,
it checks UI delegates and fonts and fails on GUI initialization errors. This
check also runs during `build` (with a display, or under `xvfb-run` on Linux).
CI builds on Java 8 and additionally runs this packaged-GUI check on Java 21.

## Grouping optional mods

Place **`optional-groups.toml` beside `pack.toml`** in your hosted pack, without
changing Packwiz or registering it in the index. Local packs work too.

```toml
version = 1 # Optional; defaults to 1. This is the config format, not pack version.

[[groups]]
id = "vr"
name = "VR Support"
description = "Enable these mods when playing with a VR headset."
mods = [
    "mods/vivecraft.pw.toml",
    "mods/vivecraft-compat.pw.toml",
]
```

Each group has an expand/collapse arrow and a checkbox to enable or disable all
its members. Expand a group to change individual mods; mixed selections show an
intermediate checkbox state and an enabled count. Search finds group names and
individual mods, expanding matches automatically. Group actions always affect
the whole group, including members hidden by a search.

- Entries match **metadata paths**, relative to `pack.toml`, not display names
  or downloaded JAR names. Only existing, optional, current-side mods can match.
- Grouping preserves existing choices and Packwiz defaults. **Save selection**
  applies changes; **Cancel** or closing the dialog discards them.
- Unlisted mods appear under **Other optional mods**. A mod listed in multiple
  groups belongs to the first group; unknown members are skipped with warnings,
  and empty groups are hidden.
- The config is fetched only when opening the optional-mod selector (including
  on already-up-to-date packs). No config means the original flat list.
- Invalid config, unsupported versions, or download failures warn and fall back
  to the flat list, without preventing installation. IDs must be unique and
  paths must stay inside the pack. Config is limited to 128 KiB, 100 groups,
  and 2,000 members per group; remote fetches have a three-second deadline.
- The CLI keeps its existing behavior and does not fetch group configuration.

See [`examples/optional-groups.toml`](examples/optional-groups.toml) for a larger
example. `./gradlew previewGui` includes sample VR and visual groups to try
without changing a real installation.

## GitHub builds and releases

Pushes to `main` and pull requests build on Java 8 and run the GUI tests
under a virtual display. The JAR is also uploaded as a workflow artifact.

- **`main`:** Each successful build publishes a stable release with a unique
  `build-<run-id>-<attempt>` tag pointing at the built commit. The new release is
  marked latest, so the updater's `/releases/latest` endpoint discovers it.
  The JAR's `Implementation-Version` matches that tag, so the bootstrapper
  does not download it again unless a newer release is published.
- **Development:** Test locally using `./gradlew build` and `./gradlew previewGui`.
  Pushes to `dev` do not build or publish anything. The branch remains available
  for development work.
- **Pull requests:** Build and test only; no release is published.

Every release asset is named **`packwiz-installer.jar`**, regardless of its tag.
No BunnyCDN credentials or personal access token are required; the workflow
uses GitHub's built-in token. Pushing tags alone does not publish a release.

Stable updater configuration:

```properties
packupdater.installer-url=https://api.github.com/repos/Jammersmurph/packwiz-installer/releases/latest
```

Release automation passes `-PinstallerVersion=<release-tag>` to Gradle before
building. Local builds default to a Git-derived version instead.
