# installer

## Index

- [purpose] Purpose
- [build] Build
- [install] What the setup does
- [update] Updating
- [uninstall] Uninstalling
- [mongodb] The bundled MongoDB
- [facts] Project facts
- [checks] Checks

## [purpose] Purpose

Builds one setup file that puts the program, Java and MongoDB on a Windows 11 laptop with no internet.
Running a later setup file updates the program and keeps the data. What gets installed and how it
starts and stops: `launcher/README.md`.

| File | Does |
|---|---|
| `build.ps1` | Checks the inputs, lays the folder out under `target\installer\layout`, compiles the setup file |
| `karate-championship.iss` | What the setup file and the uninstaller do, for Inno Setup |

## [build] Build

Needs Windows, the JDK in `.java-version` at `JAVA_HOME`, Maven, Git, and Inno Setup 7 (7.1.1 is what
it was tested with). From a checkout with nothing uncommitted:

```
powershell -ExecutionPolicy Bypass -File installer\build.ps1 -Ui <UI build folder> -MongoZip <MongoDB zip>
```

- `-Ui`: the folder the UI's own build makes, with `index.html` in it.
- `-MongoZip`: the MongoDB Community zip for Windows. `build.ps1` pins its version and SHA-256, and
  prints the download address when the file is not there. It downloads nothing.
- `-Iscc`: the path of `ISCC.exe`, only when Inno Setup is not in its usual folder.

The result is `target\installer\KarateChampionship-Setup-<version>.exe`, with its SHA-256 beside it.
Tests do not run here: build from a commit CI passed.

**The version is `version` in the root `pom.xml`,** without `-SNAPSHOT`. It goes into the file name, the
setup window, the file's properties and Windows' list of installed programs. Raise it for each file
handed out.

## [install] What the setup does

- **Installs for every account of the PC** to `C:\Program Files\Karate Championship`, with no folder
  question. Windows asks for an administrator to install, update and uninstall, and never to run the
  program. `/DIR="<path>"` changes the folder. Give it one of its own.
- **Data and logs go to `C:\ProgramData\KarateScore`,** which every account may write to. So the
  program works for whoever is signed in, and any account can change the data, but not the program.
  `/DIR` does not move this folder.
- **One account at a time.** With "Switch user" the first account stays signed in and keeps the program:
  a click in the second opens the control screen on the first one's desktop. Sign out instead, which
  stops the program.
- **Refuses while v0.0.1 is installed.** That one went to `C:\KarateScore`, for one user. Its data is
  not moved: uninstall it first, and the new version starts empty.
- **Refuses a folder name with other than ASCII characters.** Java's launcher reads its command line in
  the Windows code page, so on most machines it cannot open a jar under an Arabic path. Spaces work.
- **Arabic first:** the language question always shows, with Arabic chosen. The Arabic file is one of
  Inno Setup's official ones, under its licence.
- **Shortcuts** on the desktop and in the Start menu, with one name in both languages, so an update in
  the other language does not add a second one.
- **Needs 64-bit Windows 11,** the only one it was tested on.

## [update] Updating

1. Runs the installed launcher's `--stop` and waits. If that fails while `javaw.exe` or `mongod.exe` of
   this install is in use, it says so, exits with 7, and has replaced nothing. If neither is in use, the
   install is damaged rather than running, and the setup goes on and repairs it.
2. Deletes `launcher.jar`, `app.jar`, `lib\`, `runtime\`, `mongodb\` and `ui\`, then copies the new ones.
   `data\` and `logs\` are never touched.

- **`launcher.jar` is deleted first and copied last.** If the power goes in between, it is missing, and
  the next setup run knows there is nothing to stop. Running the same setup again repairs it.
- **`AppId` ties the versions together.** With another one, Windows lists two programs.
- **An older setup over a newer version is refused,** exit code 1: it might not read data the newer one
  wrote. After an uninstall that kept the data nothing records the version, so this check cannot help.

## [uninstall] Uninstalling

Asks whether to keep the data, then stops the program as above, and removes nothing if it cannot.
Keep is the default, and a silent uninstall keeps it. Delete removes `data\` and `logs\` in
`C:\ProgramData\KarateScore`. An Edge window still open holds files in `data\`, so it asks to close
them and try again.

## [mongodb] The bundled MongoDB

`mongod.exe` with its licence files and a pointer to its source. The four Visual C++ DLLs come from the
Microsoft installer inside the same zip and stay beside it, so nothing is installed into Windows.

To move to another version, change the version and SHA-256 at the top of `build.ps1`, taking the hash
from MongoDB's own `.sha256` file. If the build then stops at the DLLs, the packages inside
Microsoft's installer have moved: see `Add-VisualCppRuntime`.

## [facts] Project facts

- **`mongod.exe` and the setup file are not signed.** Smart App Control can block them, and
  SmartScreen warns about a setup file that was downloaded. `javaw.exe` and the DLLs keep their vendors'
  signatures, and the build fails if they do not.
- **The runtime's modules** are what `jdeps` finds, plus the list in `build.ps1` of what is reached only
  by name. A library that needs another such module fails at run time, not in the build.
- **`karate-championship.iss` keeps its byte order mark.** It marks the Arabic text as UTF-8.

## [checks] Checks

CI does not build the setup file: it needs Inno Setup 7 and MongoDB's 800 MB zip. After a change here,
build one and run it. On a machine where the program's ports are taken, start the shortcut's command
with the test ports from `[commands]` in `launcher/README.md`.

```
KarateChampionship-Setup-<version>.exe /VERYSILENT /SUPPRESSMSGBOXES /DIR="<test folder>" /LOG="<file>"
```

Cover a fresh install, a higher version over a running program, a launcher that does not stop, a
damaged `launcher.jar`, and an uninstall that keeps the data and one that deletes it. A silent install
never starts the program.

Each needs an administrator, and uses the real data folder: never check on a PC whose data matters.
