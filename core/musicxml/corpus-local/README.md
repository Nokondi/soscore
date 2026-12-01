# Local MusicXML corpus

Put MusicXML files here (`.musicxml`, `.xml` or `.mxl`, in any subfolders) to include them in the
round-trip test (`./gradlew :core:musicxml:test`) on your machine only.

Use this for files that may not be redistributed, such as MakeMusic's MusicXML example set
(https://www.musicxml.com/music-in-musicxml/example-set/). Everything in this folder except this README is
ignored by git, so these files are never committed.
