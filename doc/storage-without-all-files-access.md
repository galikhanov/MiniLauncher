# Storage without All Files Access: a Google Play build on SAF

Research note, 2026-12-07. The question: can MiniLauncher drop `MANAGE_EXTERNAL_STORAGE`
("All Files Access") for a Google Play build and use the Storage Access Framework (SAF)
instead, given that RetroArch is started with file paths?

**Outcome, 2026-12-08:** done for every build, not only Play, with no flavors. The app holds
no storage permission; Web Source was removed rather than moved to the system picker. What
was built and the facts found on the way are in AGENTS.md, "Storage" and "Rejected: Web
source", and in doc §4 and §8. The rest of this note is the research as it stood before.

Sources are pinned where they move:

- RetroArch master at [`92514b4`](https://github.com/libretro/RetroArch/tree/92514b458027008fe7cca3680bc5f3c7e125725c)
  (2026-12-07) and the [`v1.22.2`](https://github.com/libretro/RetroArch/tree/v1.22.2) tag.
- AOSP `android14-release` (the Retroid runs Android 14), spot-checked against
  `android16-release`.
- Lemuroid at [`3625bc1`](https://github.com/Swordfish90/Lemuroid/tree/3625bc121d5d79fd4b80ce930fb0f3236c9334e8)
  and Daijishou's platform files at [`3886699`](https://github.com/TapiocaFox/Daijishou/tree/38866994c836bf6c8f802d928a235772c9c07001).

Device observations come from the Retroid Pocket Classic (Android 14, build
`UKQ1.240624.001`) over read-only adb (`dumpsys package`, `appops get`, `ls`) on the same day.

---

## TL;DR

**Dropping All Files Access from MiniLauncher is the smaller half of the problem.** Play
Store RetroArch declares no storage permission at all. The installed RetroArch Plus requests
none, and upstream strips them from both Play flavors. So on stock Android 11+ it cannot
open a ROM by path, read `MiniLauncher/retroarch.cfg` or write states into
`MiniLauncher/states`, whatever MiniLauncher holds. Today's design works on the Retroid
only because its firmware does not enforce scoped storage in FUSE. The Play RetroArch there
writes states into `MiniLauncher/states` with no grant.

A Play build is still possible, but it needs a different hand-off to RetroArch, not just a
different permission:

- **ROM folders:** read through SAF tree grants and `DocumentsContract`, not `File`.
- **ROMs:** handed to RetroArch as `content://` document URIs under the tree, with a URI
  grant. This is the route upstream added for launchers in
  [PR #18805](https://github.com/libretro/RetroArch/pull/18805) (March 2026). The v1.22.2 tag
  lacks it; the installed Play build has it.
- **Generated config, saves and states:** moved into RetroArch's own storage. RetroArch reads
  and saves there by path without any permission. MiniLauncher reaches that storage through
  RetroArch's own DocumentsProvider after a one-time grant.
- **Web Source:** the automatic list of browser downloads is lost. It becomes the system file
  picker plus a copy.

Play's All Files Access policy says nothing about launchers or emulators. It lists manual
file selection as an invalid use, and it asks developers to justify why SAF is not enough.
Lemuroid, Daijisho and RetroArch all ship on Play without the permission. My reading (not
Google's) is that a declaration would be refused.

**Recommendation:** two build flavors. `github` stays as it is (All Files Access, paths).
`play` uses SAF with the hand-off above. Build `play` only after a few checks on a **stock**
Android device: the Retroid enforces nothing, so it cannot show scoped-storage failures.
Rough scope: 800–1,200 lines across about a dozen files, plus the flavors, and two to three
weeks including verification.

A finding that matters beyond Play: on a stock phone, the GitHub build needs the RetroArch
from retroarch.com with All Files Access granted. The README's "RetroArch from the Play
Store" only works on firmware like the Retroid's.

---

## 1. Play policy for `MANAGE_EXTERNAL_STORAGE`

**Who it applies to.** The policy covers apps that target API 30+ and declare the permission,
in effect since May 2021
([developer.android.com, Manage all files: Google Play notice](https://developer.android.com/training/data-storage/manage-all-files)).
An app may use it only when it cannot use the privacy-friendly APIs (SAF, MediaStore)
effectively. The use must also be a permitted one and tied to the app's core functionality
(same page;
[Play Console Help 10467955](https://support.google.com/googleplay/android-developer/answer/10467955)).

**Permitted uses** ([10467955](https://support.google.com/googleplay/android-developer/answer/10467955)):

- file management
- backup and restore
- anti-virus
- document management
- on-device search
- disk and folder encryption and locking
- device migration

The developer page lists the same kinds of app.

**Invalid uses** (same page; it says the list is not exhaustive):

- media file access
- any file selection where the user picks individual files manually

**The declaration** is the Permissions Declaration Form in Play Console. It must justify why
SAF or MediaStore is not sufficient, and the core functionality must be prominent in the
store description. An app that does not qualify or does not declare may be removed, and
deceptive use can suspend the account
([10467955](https://support.google.com/googleplay/android-developer/answer/10467955)).

**A temporary exception** is possible when three things hold: the permission enables core
functionality, no alternative exists (or the alternatives would badly hurt critical
features), and privacy is mitigated (same page).

**Launchers, emulators and game frontends** are not mentioned on either page. No official
source speaks to them.

**Assessment** (not settled by any source; only Google's review decides): MiniLauncher's use
is "read the ROM folders the user picked", which is exactly what SAF serves. Frontends on
Play do it without the permission (§6), so "no alternative" would be hard to argue. The
policy binds Play only; the GitHub APK is unaffected.

Out of scope here: Play's other declarations that a Play build of MiniLauncher would need,
such as the special-use foreground service.

---

## 2. SAF limits on Android 11–16

**Folders `ACTION_OPEN_DOCUMENT_TREE` refuses (Android 11+):**

- the root of internal storage
- the root of each SD card the manufacturer considers reliable
- `Download/`
- files inside `Android/data/` and `Android/obb/`

Source: [developer.android.com, Access documents and other files](https://developer.android.com/training/data-storage/shared/documents-files),
"Access restrictions".

The code is stricter than the page. `ExternalStorageProvider.shouldBlockFromTree` blocks
the root of every volume except USB OTG, plus `Download`, `Android`, and
`Android/data|obb|sandbox`
([android14 ExternalStorageProvider.java:295-339](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android14-release/packages/ExternalStorageProvider/src/com/android/externalstorage/ExternalStorageProvider.java#295)).
Android 16's `shouldBlockDirectoryFromTree` keeps the same rules and also blocks hidden
directories
([android16 ExternalStorageProvider.java:385-420](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android16-release/packages/ExternalStorageProvider/src/com/android/externalstorage/ExternalStorageProvider.java#385)).

For MiniLauncher this is not new. The ROM folder is already picked with this picker
([RomFolder.kt:18](../app/src/main/java/com/galikhanov/minilauncher/RomFolder.kt#L18)), so a
folder at the SD card root or `Download/` itself already cannot be picked. Subfolders such as
`SD/ROMs/gba` can.

**Grants across reboots.** A taken persistable grant "will be remembered across device
reboots"
([ContentResolver.takePersistableUriPermission](https://developer.android.com/reference/android/content/ContentResolver#takePersistableUriPermission(android.net.Uri,%20int))).
A grant stops working if its document is moved or deleted (documents-files page, "Persist
permissions").

**The cap on persisted grants** is 512 per app, in Android 14 and in Android 16
([android14 UriGrantsManagerService.java:112](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android14-release/services/core/java/com/android/server/uri/UriGrantsManagerService.java#112);
[android16 :127](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android16-release/services/core/java/com/android/server/uri/UriGrantsManagerService.java#127)).
Past it, the oldest are pruned (`maybePrunePersistedUriGrantsLocked`, android14 :557-580).
One grant per console is far below the cap, and one grant on a parent such as `ROMs/` covers
every console under it.

**Grants across app updates.** Persisted grants are removed in two places:

- a full uninstall ([ActivityManagerService.java:14710-14713](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android14-release/services/core/java/com/android/server/am/ActivityManagerService.java#14710))
- clearing the app's data (same file, :3609-3611)

A force-stop removes only non-persisted grants (:4388-4389). An update is none of these, so
persisted grants should survive it. This is inferred from source and listed as a check in §8.

**Passing a grant on.** An app that holds a URI grant can pass it to another app, through
intent flags or `Context.grantUriPermission`. The system checks that the granting app holds
an exact or prefix grant that is strong enough
([UriGrantsManagerService.java:1242-1259](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android14-release/services/core/java/com/android/server/uri/UriGrantsManagerService.java#1242),
prefix match :1294-1302).

- `FLAG_GRANT_READ_URI_PERMISSION` covers the intent's data URI and every URI in its
  `ClipData`.
- `FLAG_GRANT_PREFIX_URI_PERMISSION` extends a grant to URIs that share its prefix
  ([Intent reference](https://developer.android.com/reference/android/content/Intent#FLAG_GRANT_PREFIX_URI_PERMISSION)).
- A grant made by starting an activity belongs to that activity and is dropped when the
  activity is destroyed
  ([ActivityRecord.java:3967](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android14-release/services/core/java/com/android/server/wm/ActivityRecord.java#3967)).

---

## 3. What `java.io.File` keeps without All Files Access (API 30+)

**How FUSE decides.** Every open in shared storage goes through the FUSE daemon
(MediaProvider), which checks the uid of the app doing the open
([MediaProvider.java:9411](https://android.googlesource.com/platform/packages/providers/MediaProvider/+/refs/heads/android14-release/src/com/android/providers/media/MediaProvider.java#9411)).

- Legacy storage, All Files Access and the system gallery bypass the checks
  (`shouldBypassFuseRestrictions`, :8987-9006).
- Every other app goes through `checkAccess` on the file's MediaStore row (:9356-9393).
- For the Files and Downloads collections, that check matches only rows whose
  `owner_package_name` is the caller, plus media types the caller holds `READ_MEDIA_*` for
  ([AccessChecker.java:283-313, 351](https://android.googlesource.com/platform/packages/providers/MediaProvider/+/refs/heads/android14-release/src/com/android/providers/media/AccessChecker.java#283)).
- All Files Access is the global pass (`checkCallingPermissionGlobal`, MediaProvider.java:10156).

Case by case:

- **Files the app created itself:** readable and writable, as their owner. Without All Files
  Access, an app may create non-media files only under `Download/` or `Documents/`. That is
  the default allowed-directory list (:3929-3933), enforced at :4262-4266 unless the caller
  has All Files Access (:4245-4248).
- **A top-level folder such as `MiniLauncher/`:** cannot be created or written to.
  `isDirAccessAllowedForFuse` refuses non-default top-level folders (:9984-9996), and a `.cfg`
  inside one would fail the allowed-directory check anyway. `Documents/MiniLauncher/` would be
  allowed.
- **Files RetroArch created in a folder MiniLauncher owns:** not readable, because the owner
  is RetroArch. They are not even listed: a FUSE directory listing returns only the files
  visible to the caller (`getFilesInDirectoryForFuse`, :2635-2690). The state `.png` files
  are images and would be visible with `READ_MEDIA_IMAGES`. That permission's Play status was
  not researched here.
- **Non-media files in general (ROMs):** readable only by their owner. A ROM copied over
  USB/MTP or by another app is unreadable.
- **The path behind a tree URI:** usable with `File` only because All Files Access covers it.
  A SAF tree grant is a URI grant on the documents provider's authority. FUSE looks for URI
  grants only on the file's MediaStore URIs (`getOtherUriGrantsForPath`, MediaProvider.java:9521-9548).
  So under SAF, only `ContentResolver` and `DocumentsContract` work.
  `MediaStore.getMediaUri()` maps a document URI to a MediaStore one but "doesn't grant any
  new permissions" (documents-files page). The conversion in
  [RomFolder.kt:18-28](../app/src/main/java/com/galikhanov/minilauncher/RomFolder.kt#L18) is
  All Files Access–only.

None of this is enforced on the Retroid (§4.2). The Retroid therefore cannot test any of
this section.

---

## 4. RetroArch's side

### 4.1 What the Play builds declare

**Upstream manifests.**

- The main manifest declares `MANAGE_EXTERNAL_STORAGE`, `READ_EXTERNAL_STORAGE`
  (maxSdk 32) and `WRITE_EXTERNAL_STORAGE` (maxSdk 29)
  ([AndroidManifest.xml:12-18](https://github.com/libretro/RetroArch/blob/92514b458027008fe7cca3680bc5f3c7e125725c/pkg/android/phoenix/AndroidManifest.xml#L12)).
- Both Play flavors' manifest overlays remove all three, and `requestLegacyExternalStorage`
  too
  ([playStorePlus/AndroidManifest.xml:3-6](https://github.com/libretro/RetroArch/blob/92514b458027008fe7cca3680bc5f3c7e125725c/pkg/android/phoenix/src/playStorePlus/AndroidManifest.xml#L3);
  playStoreNormal is identical).
- The removal of `MANAGE_EXTERNAL_STORAGE` from the Play flavors is commit `88ee3cc03`,
  [#19239](https://github.com/libretro/RetroArch/pull/19239) (2026-07-21). Its message says
  the permission was unused in the Play version anyway.
- Both Play flavors target SDK 36
  ([build.gradle:91-133](https://github.com/libretro/RetroArch/blob/92514b458027008fe7cca3680bc5f3c7e125725c/pkg/android/phoenix/build.gradle#L91)).

**The installed build** (`dumpsys package com.retroarch.aarch64`):

- versionName `1.22.2 (2026-10-30)`, installer `com.android.vending`, targetSdk 36.
- Requested permissions: `INTERNET`, `REORDER_TASKS`, `VIBRATE`, `FOREGROUND_SERVICE`,
  `FOREGROUND_SERVICE_DATA_SYNC` and its own receiver permission. No storage permission.
- `appops get` reports `MANAGE_EXTERNAL_STORAGE: default`.

**Which source the Play build comes from.** The installed versionCode, 1597177398, is the
manifest's 1597175272 plus 2126 days counted from 2021-01-03, which lands on 2026-10-30
(`getPlayStoreVersionCode`,
[build.gradle:246-253](https://github.com/libretro/RetroArch/blob/92514b458027008fe7cca3680bc5f3c7e125725c/pkg/android/phoenix/build.gradle#L246)).
The manifest has carried 1597175272 on master since `b07306d8c` (2026-07-29). The v1.22.2 tag
has 1597175267. So the Play build was made on 2026-10-30 from a tree with master's manifest.
That is an inference, but a tight one: the "1.22.2" label says little about which code is
inside.

**How the Play build reaches storage: SAF.**
[PR #18336](https://github.com/libretro/RetroArch/pull/18336) (merged 2025-10-30) added SAF to
libretro-common's VFS. It also added a button to RetroArch's file browser that mounts a
picked tree.

- Paths look like `saf://<percent-encoded tree URI>/<relative path>`
  ([vfs_implementation.c:714-721](https://github.com/libretro/RetroArch/blob/92514b458027008fe7cca3680bc5f3c7e125725c/libretro-common/vfs/vfs_implementation.c#L714);
  [vfs_implementation_saf.c:217](https://github.com/libretro/RetroArch/blob/92514b458027008fe7cca3680bc5f3c7e125725c/libretro-common/vfs/vfs_implementation_saf.c#L217)).
- Persisted trees are read back at startup (`getPersistedSafTrees`,
  [RetroActivityCommon.java:1174](https://github.com/libretro/RetroArch/blob/92514b458027008fe7cca3680bc5f3c7e125725c/pkg/android/phoenix-common/src/com/retroarch/browser/retroactivity/RetroActivityCommon.java#L1174)).
- The PR's author warns that a core reaches SAF files only if it uses the VFS, and that the
  VFS is slower over SAF, readdir especially.

### 4.2 Will RetroArch read MiniLauncher's paths?

**On stock Android: no, whatever MiniLauncher holds.** FUSE checks RetroArch's own uid (§3),
so MiniLauncher's permission does not carry over:

- A ROM path fails unless RetroArch owns the file.
- `CONFIGFILE` in `MiniLauncher/` is owned by MiniLauncher, so RetroArch cannot read it.
- RetroArch cannot create the state and save files in the pinned `MiniLauncher/` folders
  (non-default top-level folder, non-media files).

This is inferred from the MediaProvider source and the manifests. It is the first item to
check on a stock device (§8).

**On the Retroid: yes, observed.** RetroArch holds no storage permission, yet it has written
state files into `/storage/emulated/0/MiniLauncher/states/Gambatte/` (latest 2026-12-04) and
reads the config beside them. This matches the project's earlier finding (commit `5eaee36`):
the firmware does not enforce scoped storage at the FUSE layer.

**What this means for the GitHub flavor.** On stock Android it needs a RetroArch with All
Files Access, which means the website build: its non-Play flavors keep the permission.

- The website build skips its own All Files Access prompt when it is started with a
  `CONFIGFILE` extra
  ([RetroActivityCommon.java:370-375](https://github.com/libretro/RetroArch/blob/92514b458027008fe7cca3680bc5f3c7e125725c/pkg/android/phoenix-common/src/com/retroarch/browser/retroactivity/RetroActivityCommon.java#L370)).
  A user who only ever starts it from MiniLauncher is never asked, so they have to open
  RetroArch directly once to grant it.
- The Play and website builds share package names: the `aarch64` and `playStorePlus` flavors
  both add the `.aarch64` suffix (build.gradle:71-72, :118). To tell them apart, MiniLauncher
  would have to look at something like whether the installed package requests
  `MANAGE_EXTERNAL_STORAGE` (`PackageInfo.requestedPermissions`).
- ES-DE's documentation says the same about Play RetroArch: it relies on SAF, needs different
  launch parameters, and ES-DE recommends the website build instead
  ([docs.es-de.org/faq-android](https://docs.es-de.org/faq-android/)).

### 4.3 What RetroArch accepts from a launcher that grants no file access

**A `content://` ROM.**
[PR #18805](https://github.com/libretro/RetroArch/pull/18805), "Allow launchers to pass
content:// URIs to RetroArch on Android" (commit `2068dafb9`, merged 2026-03-08), converts a
`content://` content path into a `saf://` VFS path before loading
([task_content.c:1352-1373](https://github.com/libretro/RetroArch/blob/92514b458027008fe7cca3680bc5f3c7e125725c/tasks/task_content.c#L1352)).

- The PR description is the interface contract. The launcher grants the URI to RetroArch,
  preferably the whole tree, because cores open files next to the content. The ROM extra is
  `DocumentsContract.buildDocumentUriUsingTree(tree, documentId)`.
- The v1.22.2 tag does not have this code. Master has had it since then, including on the
  date the installed Play build was made.
- The developer of Papaya, a Play-listed frontend, confirmed in the PR thread that it works.

**A document URI that is not under a tree** is taken whole as the tree, with path `/`
([vfs_implementation_saf.c:348](https://github.com/libretro/RetroArch/blob/92514b458027008fe7cca3680bc5f3c7e125725c/libretro-common/vfs/vfs_implementation_saf.c#L348)).
Content names derived from such a URI are then likely empty. That is inferred, and the
reason to always pass tree-based document URIs. The names matter: `SaveStates` finds states
by content name.

**Cores that open files themselves.** RetroArch copies content to a local file for cores
without VFS only when the content is `smb://` or `nfs://`
([task_content.c:1482-1485](https://github.com/libretro/RetroArch/blob/92514b458027008fe7cca3680bc5f3c7e125725c/tasks/task_content.c#L1482),
used at :1571-1582). It never does so for SAF.

- A core that needs a full path and does not use the VFS will fail on a `saf://` path.
- Cores that take the content as data get it loaded by RetroArch through the VFS.
- Lemuroid handles the same gap by copying to its cache for cores without VFS
  ([StorageAccessFrameworkProvider.kt:140, 216-228](https://github.com/Swordfish90/Lemuroid/blob/3625bc121d5d79fd4b80ce930fb0f3236c9334e8/retrograde-app-shared/src/main/java/com/swordfish/lemuroid/lib/storage/local/StorageAccessFrameworkProvider.kt#L140)).

**`CONFIGFILE`.** RetroArch reads a config through filestream, that is, through the VFS
([config_file_io.c:62](https://github.com/libretro/RetroArch/blob/92514b458027008fe7cca3680bc5f3c7e125725c/libretro-common/file/config_file_io.c#L62)),
so a `saf://` config would load. Saving would not work:

- It writes a temporary file with `fopen` and renames it over the config (`config_file_write`,
  config_file_io.c:169, :258, :275). `fopen_utf8` is plain `fopen` outside Windows
  ([fopen_utf8.h](https://github.com/libretro/RetroArch/blob/92514b458027008fe7cca3680bc5f3c7e125725c/libretro-common/include/compat/fopen_utf8.h)),
  and `fopen` cannot open `saf://`. Save Current Configuration (doc §8) would fail.
- No intent extra appends keys to a config. The extras read are `CONFIGFILE`, `ROM`,
  `LIBRETRO`, `DATADIR`, `SDCARD`, `EXTERNAL`, `IME` and a few others
  ([platform_unix.c:3203-3425](https://github.com/libretro/RetroArch/blob/92514b458027008fe7cca3680bc5f3c7e125725c/frontend/drivers/platform_unix.c#L3203)).

So the config RetroArch saves into must be a real path that RetroArch can write: its own
storage. Daijishou's RetroArch launch templates do exactly that. They pass `CONFIGFILE`
pointing at RetroArch's own `Android/data/.../files/retroarch.cfg`
([NintendoGameBoyAdvance.json:102-122](https://github.com/TapiocaFox/Daijishou/blob/38866994c836bf6c8f802d928a235772c9c07001/platforms/NintendoGameBoyAdvance.json#L102)).

**RetroArch's own DocumentsProvider.** RetroArch exports `<package>.documents`, guarded by
`MANAGE_DOCUMENTS`
([AndroidManifest.xml:60-70](https://github.com/libretro/RetroArch/blob/92514b458027008fe7cca3680bc5f3c7e125725c/pkg/android/phoenix/AndroidManifest.xml#L60)).

- On Play builds it offers two roots
  ([RetroDocumentsProvider.java:77-98](https://github.com/libretro/RetroArch/blob/92514b458027008fe7cca3680bc5f3c7e125725c/pkg/android/phoenix/src/com/retroarch/browser/provider/RetroDocumentsProvider.java#L77)):
  - "Core Data", RetroArch's internal data directory.
  - "User Data", `Android/data/<package>/files/RetroArch`.
- Documents can be opened read-write, created, deleted, renamed and moved (:123-226).
- Document IDs are absolute paths (:279-281).
- The installed build registers `com.retroarch.aarch64.documents` (dumpsys).

So once the user grants MiniLauncher one of these roots through `ACTION_OPEN_DOCUMENT_TREE`,
MiniLauncher can write the config and the recommended files there and read the states. It
also knows the absolute paths to put in `CONFIGFILE` and the directory keys, and RetroArch
then works on plain paths inside its own storage.

On the Retroid, `files/RetroArch` does not exist (`ls`; only `files/retroarch.cfg` does), so
"User Data" may not be browsable until RetroArch creates it. "Core Data" always exists. It
would also let MiniLauncher list `cores/`, which doc §4.3 says it cannot do today.

**Outcome.** "Core Data" shipped first and was then replaced by RetroArch's media folder,
`Android/media/<package>`, granted from the external storage provider. The picker cannot
open in RetroArch's provider, but it can open in the media folder, and the user can reach
that folder from outside RetroArch. The findings are in doc §8.

---

## 5. Feature by feature under SAF

Each item below says what changes for the `play` flavor; the GitHub flavor stays as it is.

**ROM folder pick** ([MainActivity.kt:956](../app/src/main/java/com/galikhanov/minilauncher/MainActivity.kt#L956)).
The same picker; `takePersistableUriPermission` is added, and the tree URI is stored instead
of a path.

**Folder scan** ([GameLibrary.kt:341](../app/src/main/java/com/galikhanov/minilauncher/GameLibrary.kt#L341)).
A `buildChildDocumentsUriUsingTree` query with `DOCUMENT_ID`, `DISPLAY_NAME` and
`MIME_TYPE`, as Lemuroid does
([StorageAccessFrameworkProvider.kt:87](https://github.com/Swordfish90/Lemuroid/blob/3625bc121d5d79fd4b80ce930fb0f3236c9334e8/retrograde-app-shared/src/main/java/com/swordfish/lemuroid/lib/storage/local/StorageAccessFrameworkProvider.kt#L87)).
Where the cost goes:

- The provider lists the folder itself and stats each child to fill its row
  (`FileSystemProvider.includeFile`,
  [FileSystemProvider.java:598](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android14-release/core/java/com/android/internal/content/FileSystemProvider.java#598)).
  The rows come back over Binder.
- For an SD card, the provider reads `/mnt/media_rw/<uuid>` directly, not through FUSE
  ([VolumeInfo.java:390-399](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android14-release/core/java/android/os/storage/VolumeInfo.java#390)).
- Today's cost is about 0.4 ms per entry over FUSE
  ([GameLibrary.kt:9-15](../app/src/main/java/com/galikhanov/minilauncher/GameLibrary.kt#L9)).
- Google cautions that iterating a large tree "might" be slow (documents-files page), and
  RetroArch's SAF author calls SAF readdir slower (#18336). No source measures the
  difference, so it is a check.

**Change detection** ([GameLibrary.kt:71](../app/src/main/java/com/galikhanov/minilauncher/GameLibrary.kt#L71)).
The tree root's `COLUMN_LAST_MODIFIED` is the folder's own `lastModified()`
(`includeFile`), so the skip-if-unchanged logic stays.

**Disc sets** ([DiscSets.kt:20, 39](../app/src/main/java/com/galikhanov/minilauncher/DiscSets.kt#L20)).
The `.m3u`/`.cue` text is read with `openInputStream`. Members are already matched by name,
so the listing's names are enough.

**Metadata CRC of a plain file.** `openInputStream` and the same CRC32 loop.

**Metadata CRC from a zip** ([MetadataScraper.kt:304-321](../app/src/main/java/com/galikhanov/minilauncher/MetadataScraper.kt#L304)).
`ZipFile` needs a path. Instead, open a `ParcelFileDescriptor` and read the central directory
with positional reads on `FileInputStream(fd).channel`: a small reader or a library that takes
a `SeekableByteChannel`. `ZipInputStream` is the wrong tool: it streams the whole archive,
and the CRC can sit after the data.

**Box art, `.rdb` files and the database** already live in private storage and do not change.

**Launch: the ROM** ([RetroArchLaunch.kt:111](../app/src/main/java/com/galikhanov/minilauncher/RetroArchLaunch.kt#L111)).
`ROM` becomes `buildDocumentUriUsingTree(tree, docId)`. The tree goes in `ClipData` with the
read and prefix flags, or is granted with `grantUriPermission` (§4.3). This needs a RetroArch
with #18805.

**Launch: the config** ([RetroArchLaunch.kt:73-95](../app/src/main/java/com/galikhanov/minilauncher/RetroArchLaunch.kt#L73)).
The config moves into RetroArch's own storage (§4.3).

- `assertConfigKeys` reads and writes through `ContentResolver` instead of `File`.
- The folders are made with `DocumentsContract.createDocument`.
- `LAUNCHER_DIR` becomes "a folder inside RetroArch's root", one per RetroArch build.

**Save Current Configuration from RetroArch's menu** keeps working, because RetroArch saves to
a path of its own. It would not work with a `saf://` config (§4.3).

**Saves and states** (doc §4.1) live in RetroArch's storage:

- Uninstalling RetroArch deletes them.
- Each RetroArch build keeps its own.
- They can be reached in the Files app through RetroArch's provider, but no longer in a
  shared `MiniLauncher/` folder.

**Slot, resume and thumbnail reads**
([SaveStates.kt:36-49](../app/src/main/java/com/galikhanov/minilauncher/SaveStates.kt#L36),
[OverlayService.kt:244](../app/src/main/java/com/galikhanov/minilauncher/OverlayService.kt#L244),
[MainActivity.kt:970](../app/src/main/java/com/galikhanov/minilauncher/MainActivity.kt#L970)).
One child query per core folder replaces the `exists()` calls, and
`BitmapFactory.decodeFileDescriptor` replaces `decodeFile`. All of it goes through RetroArch's
provider.

**Recommended config** ([RecommendedConfig.kt:77](../app/src/main/java/com/galikhanov/minilauncher/RecommendedConfig.kt#L77)).
Written through RetroArch's provider, like the config. The `#reference` stays a path into
RetroArch's own data directory, which RetroArch reads itself.

**Cores that need a path and do not use the VFS** (§4.3). With no fallback they will not
load. The fallback, as in Lemuroid, is to copy the ROM into RetroArch's own storage through
its provider and pass that path. It costs time and space, which hurts for disc images.

**Web Source: finding the downloads** ([WebDownloads.kt:95-155](../app/src/main/java/com/galikhanov/minilauncher/WebDownloads.kt#L95)).
Without All Files Access, a `MediaStore.Downloads` query returns only rows the caller owns.
The only other option is legacy write, which does not apply
([AccessChecker.java:283-296](https://android.googlesource.com/platform/packages/providers/MediaProvider/+/refs/heads/android14-release/src/com/android/providers/media/AccessChecker.java#283);
the legacy-read branch at :124-130 covers legacy apps only). Chrome's rows are invisible, and
so is the "still downloading" state.

**Web Source: moving a file** ([WebDownloads.kt:159](../app/src/main/java/com/galikhanov/minilauncher/WebDownloads.kt#L159)).
A rename is denied, because the file is not ours (§3), and `Download/` cannot be a tree (§2).
A move becomes a copy into the ROM tree followed by a delete of the original.

**Web Source alternatives.** The design that remains (MiniLauncher fetching the file itself
was rejected in AGENTS.md, "Web source"):

1. When the browser tab closes, open `ACTION_OPEN_DOCUMENT` with `EXTRA_ALLOW_MULTIPLE`, and
   `EXTRA_INITIAL_URI` on Downloads. The user ticks the files in the system picker.
   MiniLauncher copies each one into the ROM tree (`createDocument` and a stream copy), then
   tries `DocumentsContract.deleteDocument` on the original. `downloadFit()` can still
   classify the picked names. What is lost: automatic detection, pre-ticking before the pick,
   the greyed running downloads, and instant moves. The policy expects exactly this; it calls
   manual file selection an invalid reason for All Files Access (§1).
2. Register MiniLauncher as an `ACTION_VIEW`/`ACTION_SEND` target for ROM and archive types.
   "Open" on Chrome's download notification then hands over a readable URI. This works one
   file at a time and needs a console to be chosen.

### Status table

| Feature | `github` (All Files Access) | `play` (SAF) | Status under SAF |
|---|---|---|---|
| Pick a ROM folder | SAF picker, kept as a path | SAF picker, kept as a persisted tree grant | works |
| Folder change detection | `File.lastModified()` | tree root's `COLUMN_LAST_MODIFIED` | works |
| Folder scan | `File.listFiles()` over FUSE | `DocumentsContract` child query | changes (speed unknown) |
| Disc sets (m3u/cue) | `File.readLines()` | `openInputStream` | works |
| CRC of a plain ROM | `File.inputStream()` | `openInputStream` | works |
| CRC from a zip's directory | `java.util.zip.ZipFile(File)` | own central-directory reader over a `FileChannel` | changes |
| Box art, rdb, database | private storage | private storage | works |
| ROM handed to RetroArch | path | tree document URI plus grant; RetroArch with #18805 | changes |
| Cores needing a path, without VFS | work | fail unless MiniLauncher copies the ROM into RetroArch storage | lost or degraded |
| Generated config | `MiniLauncher/retroarch.cfg` | file in RetroArch's own storage, written through its provider | changes |
| RetroArch's Save Current Configuration | works | works (RetroArch's own path) | works |
| Saves and states location | shared `MiniLauncher/`, survives uninstalls | RetroArch storage; deleted with RetroArch; one per build | changes |
| Slot, resume and thumbnail reads | `File` | provider queries and descriptors | changes |
| Recommended config files | `File` | through RetroArch's provider | changes |
| One-time setup grants | All Files Access | ROM folder(s) plus RetroArch's data root (per build) | changes |
| Web Source: list what the browser downloaded | MediaStore query of Chrome's rows | not possible | lost |
| Web Source: move into the ROM folder | rename, or copy across volumes | user picks in system picker, copy, delete | changes |
| Web Source: greyed running downloads | yes | no | lost |
| Installed-cores list (doc §4.3) | not possible | possible through RetroArch's "Core Data" root | new, optional |

---

## 6. Frontends on Google Play

**Lemuroid** is on Play (its README links the listing) and targets SDK 35
([deps.kt:4](https://github.com/Swordfish90/Lemuroid/blob/3625bc121d5d79fd4b80ce930fb0f3236c9334e8/buildSrc/src/main/java/deps.kt#L4)).

- It declares `READ_EXTERNAL_STORAGE` only, with `requestLegacyExternalStorage`
  ([AndroidManifest.xml:21, 37](https://github.com/Swordfish90/Lemuroid/blob/3625bc121d5d79fd4b80ce930fb0f3236c9334e8/lemuroid-app/src/main/AndroidManifest.xml#L21)).
  Neither gives a target-35 app any non-media access.
- It picks one folder with `ACTION_OPEN_DOCUMENT_TREE` and persists a read grant
  ([StorageFrameworkPickerLauncher.kt:24-85](https://github.com/Swordfish90/Lemuroid/blob/3625bc121d5d79fd4b80ce930fb0f3236c9334e8/lemuroid-app/src/main/java/com/swordfish/lemuroid/app/shared/settings/StorageFrameworkPickerLauncher.kt#L24)).
- It indexes through `DocumentsContract`.
- It hands a ROM to its own libretro frontend as a file descriptor when the core supports
  VFS, and as a cache copy otherwise.
- It is its own frontend, so it never has to hand anything to another app.

**Daijisho** 1.8.2, installed from Play on the Retroid (`dumpsys`):

- targetSdk 36. Requests `READ_EXTERNAL_STORAGE`, which is not granted, and
  `QUERY_ALL_PACKAGES`.
- No `MANAGE_EXTERNAL_STORAGE`: the app op is `default`.
- Its RetroArch players pass `-e ROM {file.path}` and a `CONFIGFILE` in RetroArch's own
  `Android/data`
  ([NintendoGameBoyAdvance.json:102-122](https://github.com/TapiocaFox/Daijishou/blob/38866994c836bf6c8f802d928a235772c9c07001/platforms/NintendoGameBoyAdvance.json#L102)).
  Its players for SAF-aware emulators pass `{file.uri}` instead (same file).
- So its RetroArch launches depend on RetroArch reading paths, as MiniLauncher's do. A user
  in the #18805 thread got Play RetroArch working by switching the template to `{file.uri}`.

**RetroArch's own Play builds** reach storage only through SAF trees mounted from its file
browser (§4.1). It removed `MANAGE_EXTERNAL_STORAGE` from the Play flavors and never shipped
it there.

**Papaya and Beacon.** [Issue #18753](https://github.com/libretro/RetroArch/issues/18753),
written by Papaya's developer, names Papaya and Beacon as Play-listed frontends whose users
could no longer launch RetroArch games by path. That issue led to #18805, and Papaya then
adopted `content://` launches.

**ES-DE** is sold through Patreon, the Samsung Galaxy Store and Huawei AppGallery
([es-de.org](https://es-de.org/)). Its FAQ says it needs `MANAGE_EXTERNAL_STORAGE` as a
storage manager for very large libraries. It does not say why ES-DE is not on Google Play
([docs.es-de.org/faq-android](https://docs.es-de.org/faq-android/)), so this note does not
claim a reason.

**A frontend on Play with All Files Access:** none found among those checked. Without the
Play Console it cannot be established that none exists.

---

## 7. Recommendation and scope

**The verdict.** Two flavors are the right shape:

- `github` unchanged: All Files Access, `File`, paths, Web Source's automatic list.
- `play`: SAF for MiniLauncher's own reads, `content://` ROMs for RetroArch, and config and
  states in RetroArch's storage.

Do not apply for an All Files Access exception on Play (§1).

Two axes are tangled here, and it helps to keep them apart:

- **How MiniLauncher reads.** `File` with All Files Access, or SAF. This is what the flavor
  decides.
- **How RetroArch reads.** Paths work only for a RetroArch with file access (the website
  build with All Files Access) or on permissive firmware like the Retroid's. URIs plus
  RetroArch-owned storage work with Play RetroArch anywhere, provided it has #18805.

The `play` flavor must take SAF and URIs. The `github` flavor can keep paths for both. On
stock devices its users then need the website RetroArch with All Files Access granted, and
the README and Read Me should say so (§4.2).

**Before writing the `play` flavor**, run the stock-device checks in §8. A stock device means
a phone or an emulator image with Play Store and Play RetroArch, not the Retroid. The
hand-off rests on RetroArch internals that are not a documented API, in the same class as the
AI Service side door (doc §5):

- the `content://` conversion (#18805)
- the provider's roots and its absolute-path document IDs

**Rough scope of the code change** (the app is about 6,200 lines):

| Area | Files | Estimate |
|---|---|---|
| Flavors: `play` manifest removes `MANAGE_EXTERNAL_STORAGE` and the legacy permissions (`tools:node="remove"`), flavor source sets | `app/build.gradle.kts`, `src/play/AndroidManifest.xml` | small |
| A storage seam (list a folder, folder mtime, open, exists) with `File` and SAF implementations | new, plus `GameLibrary.kt`, `DiscSets.kt`, `MetadataScraper.kt`, `RomFolder.kt` | 300–450 lines |
| Zip central-directory CRC reader | `MetadataScraper.kt` or new | ~60 lines |
| Launch: tree document URI and grant; config, dirs and recommended files through RetroArch's provider | `RetroArchLaunch.kt`, `RecommendedConfig.kt`, `SaveStates.kt` | 200–300 lines |
| States, resume and thumbnails through the provider | `OverlayService.kt`, `GameScreen.kt`, `MainActivity.kt` | ~100 lines |
| Setup: a "RetroArch data" grant per RetroArch build; the Storage row reworded | `MainActivity.kt`, `SystemState.kt`, `SetupScreens.kt`, `ReadMeScreen.kt` | ~100 lines |
| Web Source on Play: picker, copy and delete | `WebDownloads.kt`, `MainActivity.kt` | ~120 lines |
| Docs: this note's outcome; the AGENTS.md invariant that the config lives in launcher-owned shared storage, which `play` breaks; doc §4.1 and §8; README | `AGENTS.md`, `doc/`, `README.md` | — |

The database needs no new column if `consoles.roms_dir` holds a tree URI in `play`. It must
not carry over between flavors, so give `play` its own `applicationId` (suffix) or accept
that the two builds never upgrade into each other.

Roughly 800–1,200 lines changed or added. Two to three weeks including verification on a
stock device and on the Retroid.

**What each flavor loses:**

- **`github`:** nothing against today. Its existing limit is that on stock Android it needs
  the website RetroArch with All Files Access, which only becomes visible now.
- **`play`:**
  - Web Source's automatic list, its pre-ticking, its greyed running downloads, and instant
    moves.
  - Saves and states in a shared, uninstall-proof `MiniLauncher/` folder. They move into
    RetroArch's storage, one set per RetroArch build.
  - Cores that need a path and lack VFS, unless MiniLauncher copies the ROM.
  - Possibly scan speed on large folders.
  - The ability to run with the v1.22.2-tag RetroArch: it needs a build with #18805.
  - An extra setup grant.

---

## 8. Open questions

### Checks the Retroid can answer

The Retroid enforces no FUSE restrictions, but every one of these goes through
`ContentResolver`, so its result still counts:

1. Does the installed Play RetroArch launch a game from
   `ROM = buildDocumentUriUsingTree(tree, docId)`, with the tree granted by `ClipData` and
   prefix flags (or `grantUriPermission`)? Try mGBA, Gambatte, Snes9x, Nestopia, PCSX ReARMed
   with a `.cue` and an `.m3u`, and DOSBox Pure. Which cores fail on a `saf://` path?
2. With such a launch, are state files named `<content name>.state<slot>`, as
   `SaveStates.stateFile` expects? Is the same true for a non-tree document URI (§4.3)?
3. Does the picker offer RetroArch's "Core Data" and "User Data" roots as trees? Can
   MiniLauncher create and write `MiniLauncher/retroarch.cfg` there? Does "User Data" work
   while `files/RetroArch` does not exist? Do RetroArch's Save Current Configuration, states
   and thumbnails land at the pinned paths inside its own storage?
4. Scan timing: list the largest ROM folder (the SD card) through `DocumentsContract`, and
   compare with today's `File.listFiles()` at about 0.4 ms per entry.
5. Zip CRC via the central directory over a `FileChannel` from `openFileDescriptor`.
6. Do persisted tree grants survive a reboot, a MiniLauncher update (`installDebug` over the
   top), and removing and reinserting the SD card?
7. Web Source on Play: are Chrome's finished files offered in `ACTION_OPEN_DOCUMENT` from
   Downloads, and are running ones hidden? Does the returned grant allow
   `DocumentsContract.deleteDocument`?

### Checks that need a stock Android device

The Retroid's FUSE does not enforce scoped storage, so it cannot show these:

8. Confirm that Play RetroArch fails with today's path launch: the ROM in shared storage, and
   `CONFIGFILE` and the state folders under `MiniLauncher/`. This is the premise of §4.2.
9. Confirm that MiniLauncher without All Files Access cannot read ROMs by path, cannot create
   `MiniLauncher/`, and sees none of Chrome's rows in `MediaStore.Downloads`. Whether the
   Retroid's MediaProvider still filters MediaStore queries, which are not FUSE opens, could
   be checked there by switching MiniLauncher's All Files Access off. That is the user's
   settings change to make.
10. The website RetroArch on a stock device: with All Files Access granted once, does
    today's GitHub flavor work unchanged?
