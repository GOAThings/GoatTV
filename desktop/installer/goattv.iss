; O instalador do GoatTV para Windows (Inno Setup 6; ver pack.sh, que o chama com /DVersion /DApp /DOut /DLanguages /DLook).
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
WizardResizable=no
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
; As imagens da janela (ver logo.ps1): só servem enquanto instala. Primeiro, para não se abrir o resto só para as ler.
Source: "{#Look}\*.bmp"; Flags: dontcopy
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
{ A janela é só o logótipo, que se enche de cor à medida que instala, na cor (escura ou clara) que o Windows pede às apps, como a app faz da primeira vez.
  A do Inno Setup fica por trás, escondida: nada nela se escolhe. }
var
  Fresh: Boolean;
  Percent, LogoWidth: Integer;
  Filled: TPanel;
  Close: TNewStaticText;

function GetDC(Wnd: HWND): LongWord; external 'GetDC@user32.dll stdcall setuponly';
function ReleaseDC(Wnd: HWND; DC: LongWord): Integer; external 'ReleaseDC@user32.dll stdcall setuponly';
function GetDeviceCaps(DC: LongWord; Index: Integer): Integer; external 'GetDeviceCaps@gdi32.dll stdcall setuponly';
function GetSystemMetrics(Index: Integer): Integer; external 'GetSystemMetrics@user32.dll stdcall setuponly';
function FindWindowEx(Parent, After: HWND; ClassName, Title: String): HWND; external 'FindWindowExW@user32.dll stdcall setuponly';
function IsWindowVisible(Wnd: HWND): Integer; external 'IsWindowVisible@user32.dll stdcall setuponly';
function GetWindowLong(Wnd: HWND; Index: Integer): LongInt; external 'GetWindowLongW@user32.dll stdcall setuponly';
function SetWindowLong(Wnd: HWND; Index, Value: LongInt): LongInt; external 'SetWindowLongW@user32.dll stdcall setuponly';
function DwmSetWindowAttribute(Wnd: HWND; Attribute: LongWord; var Value: LongWord; Size: LongWord): Integer; external 'DwmSetWindowAttribute@dwmapi.dll stdcall setuponly delayload';

function InitializeSetup: Boolean;
begin
  Fresh := not FileExists(ExpandConstant('{localappdata}\Programs\GoatTV\GoatTV.exe'));
  Result := True;
end;

{ O tamanho das letras do Windows, em percentagem. }
function MeasureScreen: Integer;
var
  DC: LongWord;
begin
#ifdef Percent
  Result := {#Percent};
#else
  DC := GetDC(0);
  Result := GetDeviceCaps(DC, 88) * 100 div 96;
  ReleaseDC(0, DC);
#endif
end;

function Sized(Value: Integer): Integer;
begin
  Result := Value * Percent div 100;
end;

function IsDark: Boolean;
var
  Light: Cardinal;
begin
  Result := RegQueryDWordValue(HKCU, 'Software\Microsoft\Windows\CurrentVersion\Themes\Personalize', 'AppsUseLightTheme', Light) and (Light = 0);
end;

{ O logótipo no tamanho mais parecido com o do ecrã. }
function LogoSize: String;
begin
  if Percent < 113 then Result := '100'
  else if Percent < 138 then Result := '125'
  else if Percent < 163 then Result := '150'
  else if Percent < 188 then Result := '175'
  else if Percent < 225 then Result := '200'
  else if Percent < 275 then Result := '250'
  else Result := '300';
end;

function Logo(Where: TWinControl; Name: String): TBitmapImage;
begin
  Name := Name + '-' + LogoSize + '.bmp';
  ExtractTemporaryFile(Name);
  Result := TBitmapImage.Create(WizardForm);
  Result.Parent := Where;
  Result.AutoSize := True;
  Result.Bitmap.LoadFromFile(ExpandConstant('{tmp}\') + Name);
end;

procedure Fill(Share: Integer);
var
  Wide: Integer;
begin
  Wide := LogoWidth * Share div 1000;
  if Wide <> Filled.Width then Filled.Width := Wide;
end;

procedure CloseClick(Sender: TObject);
begin
  PostMessage(WizardForm.Handle, $0111, 0, WizardForm.CancelButton.Handle);
end;

procedure InitializeWizard;
var
  Look: String;
  Page, Dim: TColor;
  Off, Bright: TBitmapImage;
  Words: TNewStaticText;
  Corners: LongWord;
begin
  Percent := MeasureScreen;
  if IsDark then begin Look := 'dark'; Page := $0E0B0A; Dim := $A39C98; end
  else begin Look := 'light'; Page := $F8F3F1; Dim := $746862; end;

  WizardForm.OuterNotebook.Visible := False;
  WizardForm.Bevel.Visible := False;
  WizardForm.BeveledLabel.Visible := False;
  { Fora da janela, mas a servir: o de cancelar é o que a cruz e a tecla Esc usam. }
  WizardForm.CancelButton.Left := -4000;
  WizardForm.NextButton.Left := -4000;
  WizardForm.BackButton.Left := -4000;

  WizardForm.BorderStyle := bsNone;
  WizardForm.Color := Page;
  WizardForm.ClientWidth := Sized(560);
  WizardForm.ClientHeight := Sized(380);
  WizardForm.Left := (GetSystemMetrics(0) - WizardForm.Width) div 2;
  WizardForm.Top := (GetSystemMetrics(1) - WizardForm.Height) div 2;

  Off := Logo(WizardForm, Look + '-off');
  LogoWidth := Off.Width;
  Off.Left := (WizardForm.ClientWidth - Off.Width) div 2;
  Off.Top := Sized(72);

  { O mesmo a cores, por cima: alarga da esquerda para a direita. }
  Filled := TPanel.Create(WizardForm);
  Filled.Parent := WizardForm;
  Filled.BevelOuter := bvNone;
  Filled.ParentBackground := False;
  Filled.Color := Page;
  Filled.SetBounds(Off.Left, Off.Top, 0, Off.Height);
  Bright := Logo(Filled, Look);
  Bright.Left := 0;
  Bright.Top := 0;

  Words := TNewStaticText.Create(WizardForm);
  Words.Parent := WizardForm;
  Words.Font.Name := 'Segoe UI';
  Words.Font.Height := -Sized(16);
  Words.Font.Color := Dim;
  Words.Color := Page;
  Words.Caption := SetupMessage(msgWizardInstalling);
  Words.Left := (WizardForm.ClientWidth - Words.Width) div 2;
  Words.Top := Off.Top + Off.Height + Sized(32);

  Close := TNewStaticText.Create(WizardForm);
  Close.Parent := WizardForm;
  Close.Font.Name := 'Segoe UI Symbol';
  Close.Font.Height := -Sized(15);
  Close.Font.Color := Dim;
  Close.Color := Page;
  Close.Caption := #$2715;
  Close.Cursor := crHand;
  Close.OnClick := @CloseClick;
  Close.Left := WizardForm.ClientWidth - Close.Width - Sized(16);
  Close.Top := Sized(12);

  { WS_EX_COMPOSITED: a janela pinta-se toda de uma vez. Sem isto o logótipo piscava ao encher-se. }
  SetWindowLong(WizardForm.Handle, -20, GetWindowLong(WizardForm.Handle, -20) or $02000000);

  { Os cantos do Windows 11; o 10 não os tem. }
  try
    Corners := 2;
    DwmSetWindowAttribute(WizardForm.Handle, 33, Corners, 4);
  except
  end;
end;

procedure CurInstallProgressChanged(CurProgress, MaxProgress: Integer);
begin
  if MaxProgress > 0 then Fill(CurProgress div (MaxProgress div 1000 + 1));
end;

function AppWindow: HWND;
begin
  Result := FindWindowEx(0, 0, 'SunAwtFrame', 'GoatTV');
end;

{ Quem abre o instalador com a app aberta: ela fecha-se como pela cruz. (O que não fechar, fecha-o o Inno Setup.) }
function PrepareToInstall(var NeedsRestart: Boolean): String;
var
  I: Integer;
begin
  Result := '';
  if AppWindow <> 0 then PostMessage(AppWindow, $0010, 0, 0);
  for I := 1 to 50 do if AppWindow <> 0 then Sleep(100);
end;

{ Nenhuma página do Inno Setup se vê, e as que ele abre assim mesmo (a de "pronto a instalar", a que pergunta se pode fechar o que está aberto) ficavam à
  espera de alguém: segue-se em frente. }
procedure CurPageChanged(CurPageID: Integer);
begin
  if (CurPageID <> wpInstalling) and (CurPageID <> wpFinished) then begin
    Log(Format('Page %d: next', [CurPageID]));
    WizardForm.PreparingYesRadio.Checked := True;
    PostMessage(WizardForm.Handle, $0111, 0, WizardForm.NextButton.Handle);
  end;
end;

{ No fim, o logótipo cheio fica até se ver a janela da app. }
procedure CurStepChanged(CurStep: TSetupStep);
var
  I: Integer;
  App: HWND;
begin
  if CurStep = ssPostInstall then begin
    Close.Visible := False;
    Fill(1000);
    WizardForm.Update;
    for I := 1 to 80 do begin
      App := AppWindow;
      if (App <> 0) and (IsWindowVisible(App) <> 0) then Break;
      Sleep(100);
    end;
  end;
end;

{ Quem apagou o atalho do ambiente de trabalho não o quer de volta em cada versão. }
function FirstTime: Boolean;
begin
  Result := Fresh;
end;
