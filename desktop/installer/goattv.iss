; O instalador do GoatTV para Windows (Inno Setup 6; ver pack.sh, que o chama com /DVersion /DApp /DOut /DLanguages).
;
; Abre-se e fica feito: sem perguntas, só para quem o abre, em %LOCALAPPDATA%\Programs\GoatTV, e no fim a app abre-se. Uma versão nova instala-se por
; cima da anterior da mesma maneira, e a app volta a abrir-se. As definições ficam em %LOCALAPPDATA%\GoatTV, ao atualizar e ao desinstalar.

[Setup]
; É por este que uma versão troca a anterior: nunca muda.
AppId={{06CD682C-546E-41C2-B39C-0B8D253C5B45}
AppName=GoatTV
AppVersion={#Version}
AppVerName=GoatTV {#Version}
AppPublisher=GOAT
AppPublisherURL=https://github.com/GOAThings/GoatTV
AppSupportURL=https://github.com/GOAThings/GoatTV/issues
VersionInfoVersion={#Version}
DefaultDirName={localappdata}\Programs\GoatTV
PrivilegesRequired=lowest
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
MinVersion=10.0.17763
DisableWelcomePage=yes
DisableDirPage=yes
DisableProgramGroupPage=yes
DisableReadyPage=yes
DisableFinishedPage=yes
ShowLanguageDialog=no
WizardStyle=modern
SetupIconFile=..\icon\goattv.ico
WizardSmallImageFile=images\small-55.bmp,images\small-83.bmp,images\small-110.bmp,images\small-138.bmp
UninstallDisplayIcon={app}\GoatTV.exe
UninstallDisplayName=GoatTV
CloseApplications=force
RestartApplications=no
; O Java só usa o arquivo de arranque (app\goattv.aot) se os ficheiros tiverem a hora com que foi feito.
TimeStampsInUTC=yes
TimeStampRounding=0
Compression=lzma2/max
SolidCompression=yes
LZMANumBlockThreads=4
OutputDir={#Out}
OutputBaseFilename=GoatTV-Setup-{#Version}

[Languages]
#include Languages

[InstallDelete]
; O que a versão anterior tinha e esta já não.
Type: filesandordirs; Name: "{app}\app"
Type: filesandordirs; Name: "{app}\runtime"

[Files]
Source: "{#App}\*"; DestDir: "{app}"; Flags: ignoreversion recursesubdirs createallsubdirs

[Icons]
Name: "{autoprograms}\GoatTV"; Filename: "{app}\GoatTV.exe"
Name: "{autodesktop}\GoatTV"; Filename: "{app}\GoatTV.exe"; Check: FirstTime

[Run]
Filename: "{app}\GoatTV.exe"; Flags: nowait

[UninstallRun]
Filename: "{sys}\taskkill.exe"; Parameters: "/F /IM GoatTV.exe"; Flags: runhidden; RunOnceId: "close"

[UninstallDelete]
Type: filesandordirs; Name: "{app}"

[Code]
var
  Fresh: Boolean;

function InitializeSetup: Boolean;
begin
  Fresh := not FileExists(ExpandConstant('{localappdata}\Programs\GoatTV\GoatTV.exe'));
  Result := True;
end;

{ Por onde vai, sem o nome de cada ficheiro. }
procedure InitializeWizard;
begin
  WizardForm.FilenameLabel.Visible := False;
end;

{ Quem apagou o atalho do ambiente de trabalho não o quer de volta em cada versão. }
function FirstTime: Boolean;
begin
  Result := Fresh;
end;
