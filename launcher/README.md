# launcher

## Index

- [purpose] Purpose
- [build] Build
- [layout] Installed layout
- [commands] Start and stop
- [flow] What a start does
- [facts] Project facts
- [logs] Logs
- [tests] Tests

## [purpose] Purpose

Starts MongoDB, the application and the control window from one shortcut on the offline Windows
laptop, and stops them cleanly. The hosted server never carries it. The operator reads Arabic and is
not technical: everything on screen is Arabic first, English beside it, and says what to do.

## [build] Build

`mvn -f launcher/pom.xml verify` builds `launcher/target/launcher.jar`. The root `mvn verify` does not
touch this folder.

- **A pom of its own, not a module of the root pom.** The root builds a jar, and Maven allows modules
  only under a pom that builds nothing, so joining them would move every source of the application.
- **`LauncherPomTest` keeps the two poms on the same versions:** framework, JDK and checks.
- **The same checks as the root,** at zero findings, without a coverage floor: most of the launcher
  runs in the processes `LauncherIT` starts, which a coverage agent does not see.
- **The jar holds only the launcher.** The MongoDB driver is the one in the application's `lib`
  folder, through the manifest, so there is one copy of it.

## [layout] Installed layout

The program is in `C:\Program Files\Karate Championship`, which the launcher finds from its own jar. What
it writes is in `C:\ProgramData\KarateScore`, because only an administrator can write to the first.
Neither depends on the working directory or the user profile. `-Dlauncher.data-folder=<path>` moves
the second, for a test.

| Path | What | On an upgrade |
|---|---|---|
| `runtime\` | A Java 25 runtime with `bin\javaw.exe` | Replaced |
| `mongodb\bin\` | `mongod.exe` and the four VC runtime DLLs beside it | Replaced |
| `launcher.jar` | This module | Replaced |
| `app.jar`, `lib\` | The application, extracted: see below | Replaced. Delete `lib\` first, so no old library stays |
| `ui\` | The UI build, with `index.html` | Replaced |
| `data\`, in the data folder | `db` (MongoDB), `edge` (the browser profile), `tomcat`, and the lock and request files | **Kept** |
| `logs\`, in the data folder | See `[logs]` | Kept |

`app.jar` is not the jar the build makes, but that jar extracted, named `app.jar` first:

```
copy target\karate-championship-<version>.jar <work>\app.jar
java -Djarmode=tools -jar <work>\app.jar extract --destination <layout>
```

The launcher creates `data\` and `logs\`. The runtime needs `java.desktop`, `java.management`,
`java.net.http` and `java.logging` for the launcher, beside what the application needs.

## [commands] Start and stop

| Command | Does | Exit code |
|---|---|---|
| `runtime\bin\javaw.exe -jar launcher.jar` | Starts everything. Already running: opens the control screen again. A failure still on screen: closes it and starts again | 0, or 1 after showing a failure |
| `runtime\bin\javaw.exe -jar launcher.jar --stop` | Closes a running launcher, waits until it and MongoDB have exited, and stops a leftover MongoDB. Shows nothing | 0 when nothing runs any more, 1 when it did not stop in 90 seconds |

Give both paths in full:
`"C:\Program Files\Karate Championship\runtime\bin\javaw.exe" -jar "C:\Program Files\Karate Championship\launcher.jar"`.
The installer runs `--stop` and waits for it before it replaces or removes a file. On exit code 1 it
replaces nothing: see `[update]` in `installer/README.md`. The Edge windows stay open: they hold only
`data\edge`, so an uninstaller that deletes the data asks for them to be closed first.

For testing, a system property before `-jar` changes a setting in `launcher.properties`, such as
`-Dlauncher.app-port=8887`. A data folder keeps the MongoDB port it was created with, because the
port is stored in the replica set.

## [flow] What a start does

1. Takes the lock in `data\`. If another launcher holds it, hands it a request and exits.
2. Checks the program files, stops a leftover of its own `mongod.exe`, and checks both ports.
3. Starts MongoDB on `127.0.0.1:27027`, and initiates the replica set if that was never done.
4. With no Admin stored, asks for the first one.
5. Runs the application on `127.0.0.1:8787` under `local`, and waits for the readiness probe.
6. Opens `/control` in Edge, adds the tray icon and watches both. If either ends, it says so.

A stop closes the application, then MongoDB.

## [facts] Project facts

- **One Java process.** The application runs inside the launcher's, so a killed launcher takes it
  along. `Application` calls its main class and hands it settings as system properties, which win
  over the machine's environment variables.
- **The application is closed through the framework's own admin bean,**
  `spring.application.admin.enabled`, and its shutdown hook is off. MongoDB must outlive it, and two
  shutdown hooks run in no order.
- **The application must be extracted,** not run from its one jar. The nested jars need the
  framework's class loader and URL handlers, which work only when that jar starts the process.
- **MongoDB runs in a Windows Job Object** that ends it with the launcher, however the launcher ends.
  The operating system closes the job, so no code needs to run.
- **Only the install's own `mongod.exe` is ever stopped,** matched by its full path. Another program
  on a port gets a message and is left alone.
- **A leftover is ended by force when `app.jar` or `lib\` is gone,** because the MongoDB driver went with
  them. Its journal repairs the data on the next start.
- **`shutdown` needs no `force`** on this one-member set, tested on MongoDB 8.0.34. Ending MongoDB by
  force is the last resort when it does not obey in 30 seconds, and the launcher log says so.
- **The first Admin's password** goes to the application as a system property inside the process, so
  it is on no command line and in no environment block, and is cleared once the application is up. The
  prompt refuses what the application would: see `[accounts]` in
  `src/main/java/com/management/config/README.md`.
- **Whether an Admin exists is read from the `account` collection.** Renaming it, or the role field,
  breaks the first start, and `LauncherIT` fails.
- **A request to the running launcher is a file in `data\`,** not a socket: no port, and only someone
  who may write there can stop the program.
- **Edge gets `--disable-sync`.** Without it, Edge signed itself in with the Windows account.

## [logs] Logs

| File in `logs\` | Holds |
|---|---|
| `launcher.0.log` | What the launcher did, and every failure in full. The newest of three |
| `launcher-stop.0.log`, `launcher-second.0.log` | The same for `--stop`, and for a click while running |
| `app.log` | The application |
| `mongod.log`, `mongod-output.log` | MongoDB, and what it printed before its log opened |
| `console.log` | Anything a library printed |

## [tests] Tests

`*Test` runs anywhere with a JDK. `LauncherIT` runs the launcher as a process, in a folder laid out as
above, with the real application and a real `mongod.exe`. Only the screen is scripted. It uses ports
8887 and 27127, so a running program is not disturbed. It needs Windows and two things:

```
mvn -f launcher/pom.xml verify -Dlauncher.it.app=<folder with app.jar and lib> -Dlauncher.it.mongod=<path of mongod.exe>
```

Without them it is reported as skipped, with the reason. CI sets `-Dlauncher.it.required=true`, which
turns a skip into a failure. CI uses the `mongod.exe` its Windows runner already has, which can be
an older major version than the one shipped.

What no test covers: the windows, the tray icon and Edge on a real screen, and Windows signing out.
