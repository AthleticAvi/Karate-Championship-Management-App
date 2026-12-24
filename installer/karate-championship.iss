; The setup file for the offline laptop. Compiled by build.ps1, which passes Version, Layout and
; OutputDir. How and why: installer/README.md.

#if Ver < EncodeVer(7, 0, 0)
  #error Inno Setup 7 is needed
#endif

#define EnglishName "Karate Championship"
#define ArabicName "برنامج بطولة الكاراتيه"
; One name in both languages, so an update in the other language never adds a second shortcut.
#define BothNames ArabicName + " - " + EnglishName
; What the program writes. The launcher finds the same folder by itself, in InstallFolder.java.
#define DataFolder "{commonappdata}\KarateScore"
; Identifies the installed program. Changing it breaks updating: see [update] in the README.
#define Id "{84D003ED-3D7D-4344-A481-73CA53AE0FBA}"

[Setup]
AppId={{#Id}
AppName={cm:ProgramName}
AppVersion={#Version}
AppPublisher={#EnglishName}
UninstallDisplayName={#BothNames}
VersionInfoVersion={#Version}
VersionInfoProductName={#EnglishName}
VersionInfoDescription={#EnglishName} Setup
OutputDir={#OutputDir}
OutputBaseFilename=KarateChampionship-Setup-{#Version}
DefaultDirName={autopf}\Karate Championship
DisableDirPage=yes
DisableProgramGroupPage=yes
PrivilegesRequired=admin
SetupArchitecture=x64
ArchitecturesAllowed=x64os
ArchitecturesInstallIn64BitMode=x64os
MinVersion=10.0.22000
SetupMutex=KarateChampionshipSetup
; The launcher closes the program, in PrepareToInstall. Setup itself closes nothing.
CloseApplications=no
; Cancelling half way would leave no working program.
AllowCancelDuringInstall=no
; Always asks, with Arabic chosen, whatever the language of Windows is.
ShowLanguageDialog=yes
LanguageDetectionMethod=none
Compression=lzma2/max
SolidCompression=yes
WizardStyle=modern

[Languages]
Name: "arabic"; MessagesFile: "compiler:Languages\Arabic.isl"
Name: "english"; MessagesFile: "compiler:Default.isl"

[Messages]
arabic.ReadyLabel1=برنامج بطولة الكاراتيه، الإصدار {#Version}
english.ReadyLabel1={#EnglishName}, version {#Version}
arabic.ReadyLabel2b=انقر على «تثبيت» للبدء.%n%nإذا كان البرنامج مثبتًا من قبل، فسيتم تحديثه، وتبقى بياناتك كما هي. وإذا كان يعمل الآن، فسيتم إغلاقه أولًا.
english.ReadyLabel2b=Click Install to begin.%n%nIf the program is already installed, it is updated and your data stays as it is. If it is running now, it is closed first.

[CustomMessages]
arabic.ProgramName={#ArabicName}
english.ProgramName={#EnglishName}
arabic.StartNow=تشغيل البرنامج الآن
english.StartNow=Start the program now
arabic.NewerInstalled=الإصدار المثبت على هذا الكمبيوتر (%1) أحدث من هذا الإصدار ({#Version}). لم يتغير أي شيء. استخدم ملف التثبيت الأحدث.
english.NewerInstalled=The version installed on this computer (%1) is newer than this one ({#Version}). Nothing was changed. Use the newer setup file.
arabic.OldInstalled=الإصدار 0.0.1 مثبت على هذا الكمبيوتر، ويجب إلغاء تثبيته أولًا. لم يتغير أي شيء.%n%nافتح «التطبيقات المثبتة» في إعدادات Windows، وألغِ تثبيت البرنامج، ثم شغّل ملف التثبيت هذا مرة أخرى.%n%nلن تنتقل البيانات القديمة إلى هذا الإصدار.
english.OldInstalled=Version 0.0.1 is installed on this computer, and has to be uninstalled first. Nothing was changed.%n%nOpen Installed apps in Windows Settings, uninstall the program, then run this setup file again.%n%nThe old data does not move to this version.
arabic.FolderNotEnglish=يجب أن يحتوي اسم مجلد التثبيت على أحرف إنجليزية وأرقام فقط. لم يتغير أي شيء. المجلد:%n%1
english.FolderNotEnglish=The name of the install folder must have only English letters and digits. Nothing was changed. The folder:%n%1
arabic.CannotStop=لم نتمكن من إغلاق البرنامج، لذلك لم يتغير أي شيء. أغلق البرنامج من أيقونته بجانب الساعة، أو أعد تشغيل الكمبيوتر، ثم حاول مرة أخرى.
english.CannotStop=The program could not be closed, so nothing was changed. Close it from its icon near the clock, or restart the computer, then try again.
arabic.DataQuestion=هل تريد الاحتفاظ بالبيانات؟
english.DataQuestion=Keep the data?
arabic.DataExplained=البيانات هي اللاعبون والمباريات والحسابات. إذا احتفظت بها، فستجدها عند تثبيت البرنامج مرة أخرى.
english.DataExplained=The data is the athletes, the bouts and the accounts. If you keep it, it is there when you install the program again.
arabic.KeepData=الاحتفاظ بالبيانات
english.KeepData=Keep the data
arabic.DeleteData=حذف البيانات نهائيًا%nلا يمكن استعادتها بعد الحذف
english.DeleteData=Delete the data for good%nIt cannot be brought back
arabic.DataInUse=لم نتمكن من حذف كل البيانات. أغلق نوافذ البرنامج المفتوحة في متصفح Edge، ثم حاول مرة أخرى. المجلد:%n%1
english.DataInUse=Not all of the data could be deleted. Close the program's open Edge windows, then try again. The folder:%n%1

; Every account of the PC runs the program, so each may write here, and none to the program itself.
[Dirs]
Name: "{#DataFolder}"; Permissions: users-modify

; launcher.jar goes first and comes back last, so while it is there the program is complete.
[InstallDelete]
Type: files; Name: "{app}\launcher.jar"
Type: files; Name: "{app}\app.jar"
Type: filesandordirs; Name: "{app}\lib"
Type: filesandordirs; Name: "{app}\runtime"
Type: filesandordirs; Name: "{app}\mongodb"
Type: filesandordirs; Name: "{app}\ui"

[Files]
Source: "{#Layout}\*"; DestDir: "{app}"; Excludes: "\launcher.jar"; Flags: ignoreversion recursesubdirs createallsubdirs
Source: "{#Layout}\launcher.jar"; DestDir: "{app}"; Flags: ignoreversion

; The setup did not make the folder when it installs over data that was kept, so it needs telling.
[UninstallDelete]
Type: dirifempty; Name: "{app}"
Type: dirifempty; Name: "{#DataFolder}"

[Icons]
Name: "{autodesktop}\{#BothNames}"; Filename: "{app}\runtime\bin\javaw.exe"; Parameters: "-jar ""{app}\launcher.jar"""; WorkingDir: "{app}"
Name: "{autoprograms}\{#BothNames}"; Filename: "{app}\runtime\bin\javaw.exe"; Parameters: "-jar ""{app}\launcher.jar"""; WorkingDir: "{app}"

[Run]
Filename: "{app}\runtime\bin\javaw.exe"; Parameters: "-jar ""{app}\launcher.jar"""; WorkingDir: "{app}"; Description: "{cm:StartNow}"; Flags: postinstall nowait skipifsilent runasoriginaluser

[Code]
const
  UninstallKey = 'Software\Microsoft\Windows\CurrentVersion\Uninstall\{#Id}_is1';

{ Version 0.0.1 was installed for one user, in a folder of its own. Beside this one it would hold the
  ports. The folder is checked too: the administrator who runs this setup can be another user. }
function IsOldInstalled: Boolean;
begin
  Result := RegKeyExists(HKCU, UninstallKey) or FileExists(ExpandConstant('{sd}\KarateScore\launcher.jar'));
end;

{ An older program must not open data that a newer one has written. }
function InitializeSetup: Boolean;
var
  InstalledText: String;
  Installed, Ours: Int64;
begin
  Result := True;
  if IsOldInstalled then
  begin
    Log('Refused: version 0.0.1 is installed');
    SuppressibleMsgBox(CustomMessage('OldInstalled'), mbError, MB_OK, IDOK);
    Result := False;
  end
  else if RegQueryStringValue(HKLM, UninstallKey, 'DisplayVersion', InstalledText)
    and StrToVersion(InstalledText, Installed) and StrToVersion('{#Version}', Ours)
    and (ComparePackedVersion(Installed, Ours) > 0) then
  begin
    Log('Refused: version ' + InstalledText + ' is installed, which is newer');
    SuppressibleMsgBox(FmtMessage(CustomMessage('NewerInstalled'), [InstalledText]),
      mbError, MB_OK, IDOK);
    Result := False;
  end;
end;

function IsAscii(Text: String): Boolean;
var
  Position: Integer;
begin
  Result := True;
  for Position := 1 to Length(Text) do
    if Ord(Text[Position]) > 126 then
      Result := False;
end;

{ Windows refuses to open a program for writing while it runs. Any other refusal counts as running
  too, because the file could not be replaced either. }
function IsInUse(Path: String): Boolean;
var
  Stream: TFileStream;
begin
  Result := False;
  if FileExists(Path) then
    try
      Stream := TFileStream.Create(Path, fmOpenReadWrite or fmShareExclusive);
      Stream.Free;
    except
      Result := True;
    end;
end;

{ Whether nothing of the program runs any more. The launcher closes itself and MongoDB, and its exit
  code says so. A damaged launcher fails too, with nothing running, and must not block its own repair
  or removal, so a failure counts only while Java or MongoDB is in use. }
function StopProgram: Boolean;
var
  Java, Launcher: String;
  ExitCode: Integer;
begin
  Java := ExpandConstant('{app}\runtime\bin\javaw.exe');
  Launcher := ExpandConstant('{app}\launcher.jar');
  Result := True;
  if FileExists(Java) and FileExists(Launcher) then
  begin
    Result := Exec(Java, '-jar "' + Launcher + '" --stop', ExpandConstant('{app}'), SW_HIDE,
      ewWaitUntilTerminated, ExitCode) and (ExitCode = 0);
    Log('Stopping the program, exit code ' + IntToStr(ExitCode));
    if not Result then
      Result := not IsInUse(Java) and not IsInUse(ExpandConstant('{app}\mongodb\bin\mongod.exe'));
  end;
end;

{ Any text returned here stops the setup before it replaces a file. }
function PrepareToInstall(var NeedsRestart: Boolean): String;
begin
  Result := '';
  if not IsAscii(ExpandConstant('{app}')) then
    Result := FmtMessage(CustomMessage('FolderNotEnglish'), [ExpandConstant('{app}')])
  else if not StopProgram then
    Result := CustomMessage('CannotStop');
end;

{ A silent uninstall has nobody to ask, so it keeps the data. }
function MayDeleteData: Boolean;
begin
  Result := not UninstallSilent
    and (SuppressibleTaskDialogMsgBox(CustomMessage('DataQuestion'), CustomMessage('DataExplained'),
      mbConfirmation, MB_YESNO, [CustomMessage('KeepData'), CustomMessage('DeleteData')], 0,
      IDYES) = IDNO);
end;

procedure DeleteFolder(Folder: String);
begin
  while DirExists(Folder) and not DelTree(Folder, True, True, True) do
    if SuppressibleMsgBox(FmtMessage(CustomMessage('DataInUse'), [Folder]), mbError,
      MB_RETRYCANCEL, IDCANCEL) = IDCANCEL then
      Exit;
end;

{ Runs after the operator confirmed, and before any file is removed. The question comes before the
  stop: while it is open, the program could be started again. }
procedure CurUninstallStepChanged(CurUninstallStep: TUninstallStep);
var
  DeleteData: Boolean;
begin
  if CurUninstallStep <> usUninstall then
    Exit;
  DeleteData := MayDeleteData;
  if not StopProgram then
  begin
    SuppressibleMsgBox(CustomMessage('CannotStop'), mbError, MB_OK, IDOK);
    Abort;
  end;
  if DeleteData then
  begin
    DeleteFolder(ExpandConstant('{#DataFolder}\data'));
    DeleteFolder(ExpandConstant('{#DataFolder}\logs'));
  end;
end;
