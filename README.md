# ZiiJHayDupe

<p align="center"><img src="docs/banner.png" alt="ZiiJHayDupe banner" width="100%"></p>

Finds copies of the same file — even when one is called
"1. Example.mp3" and the other "Example.mp3" — and removes the
extra copies safely. Also batch-cleans track numbers from file
names ("27. You Don't Know Me.mp3" → "You Don't Know Me.mp3").

- Only the same file counts as a duplicate: identical size,
  identical contents (full check up to 16 MB, sampled above),
  and the same name. Different songs that share a name are
  different files and are never marked; identical contents
  under different names (icon packs, app assets) are not
  duplicates either — the name is what each file is for.
- Optional "Show more matches" setting (off by default) lists
  those near-matches for manual review; nothing there is
  marked automatically.
- Hidden folders (".aceself" and the like) are skipped by
  default; "Include hidden folders" in Settings scans them.
- Name cleaning (track numbers, copy marks like "(1)" and
  "- Copy") decides which copy is suggested to keep and the
  clean name it is renamed to after removal.
- One copy in every group always stays. Review before removal;
  Android 11+ sends files to the system trash first.
- Clean names tab: preview old → new, per-file checkboxes,
  folder filter, collisions skipped and flagged as likely
  duplicates. Nothing is ever overwritten.
- Scans music, photos, videos, downloads, optional whole
  storage, plus any folder you pick. No root. No internet.
- Light / Dark / Automatic, Inter, C2 miniature mascot.

Made by Carl Justine Dagohoy / ZiiJHayy. Free and lightweight,
made for every phone. Android 8.0+.

Build: `sh build/manual/build.sh` (manual toolchain; the Gradle
project also builds normally). Signing key in `signing/` — keep
it, every update depends on it.
