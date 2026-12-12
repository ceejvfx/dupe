# Dupe by CJVFX

Version 0.18 (versionCode 18). Report a problem is here:
Settings opens an in-app feedback form (bug / suggestion /
question / other) with an optional screenshot you pick, the
exact app/version and phone lines shown before sending, and
an offline draft that stays on the phone. Sending hands the
report to your own email app (addressed to the developer)
or share sheet to review first; copy is the fallback.
Nothing is uploaded or sent from inside Dupe.
Safety unchanged: only the same file (same name AND same
contents) is pre-marked, and Back never clears marks.

Finds copies of the same file — even when one is called
"1. Example.mp3" and the other "Example.mp3" — and removes the
extra copies safely. Also batch-cleans track numbers from file
names ("27. You Don't Know Me.mp3" → "You Don't Know Me.mp3").

- Only the same file counts as a duplicate: identical size,
  identical contents (checked in full at any size, and
  checked again right before removal), and the same name. Different songs that share a name are
  different files and are never marked; identical contents
  under different names (icon packs, app assets) are not
  duplicates either — the name is what each file is for.
- Optional "Show more matches" setting (off by default) lists
  those near-matches for manual review; nothing there is
  marked automatically.
- Hidden folders and files (".aceself" and the like) are
  skipped by default; "Include hidden folders" in Settings
  scans them.
- Name cleaning (track numbers, copy marks like "(1)" and
  "- Copy") decides which copy is suggested to keep and the
  clean name it is renamed to after removal.
- One copy in every group always stays. Review before removal;
  Android 11+ sends files to the system trash first.
- Clean names tab: preview old → new, per-file checkboxes,
  folder filter, collisions skipped and flagged as likely
  duplicates. Nothing is ever overwritten.
- Scans music, photos, videos, downloads, optional whole
  storage, plus any folder you pick. Normal mode needs no
  root; optional Shizuku/Root modes scan all of shared
  storage (deletion there is permanent, and the app says
  so before it happens). Internet is used only for the
  once-a-day CJVFX update check.
- Works offline — online just makes it better. Scanning,
  grouping, similar-photo review, scheduled scans and
  removal all happen on the phone; the only internet use
  is the optional once-a-day update check, which simply
  skips when offline. No nagging, no blocking.
- Similar photos (optional, off by default): perceptual
  hash groups burst shots / resized copies for review
  only — never pre-marked, never auto-deleted.
- Share files or a folder to Dupe from another app to
  scan them with your library; scheduled daily/weekly
  scans that only notify (never delete); a Quick Settings
  tile to start a scan; what's-new after updates; crash
  report copy in Settings.
- Plain-language first-run guide (once, re-openable from
  Settings > Help) explaining that only the same name AND
  same contents count, and that similar photos are
  review-only; Help covers Normal/Shizuku/Root, permanent
  deletion, scheduled scans and offline use. Scan is the
  one main action on the Scan tab; empty states offer a
  one-tap scan, and "no duplicates" is shown as good news.
- Light / Dark / Automatic, accent colours, haptics and
  animation controls, Inter, C2 miniature mascot.

Made by Carl Justine Dagohoy / CJVFX. Free and lightweight,
made for every phone. Android 8.0+.

Build: `sh build/manual/build.sh` (manual toolchain; the Gradle
project also builds normally). Signing key in `signing/` — keep
it, every update depends on it.
