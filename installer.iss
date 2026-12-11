; =============================================================================
; HesabuDeskPro Finance System â€” Inno Setup installer script
; =============================================================================
; Packages the self-contained jpackage app-image (target\app-image\HesabuDeskPro)
; into a native Windows setup wizard:
;
;   welcome -> EULA -> install folder -> progress -> "Completed Setup" screen
;   with a checked "Launch HesabuDeskPro" checkbox that opens the app on Finish.
;
; Build from the project root (version injected by build-installer.bat):
;   ISCC.exe installer.iss /DAppVersion=1.3.0
; =============================================================================

#ifndef AppVersion
#define AppVersion "1.3.0"
#endif

#define AppName "HesabuDeskPro"
#define AppDisplayName "HesabuDeskPro Finance System"
#define AppPublisher "Thor Technologies"
#define AppExe "HesabuDeskPro.exe"

[Setup]
; Stable identity for Add/Remove Programs and upgrade detection â€” never change.
AppId={{7E3F5A2C-9B41-4D8E-A6C0-1F2D3B4C5A6B}
AppName={#AppDisplayName}
AppVersion={#AppVersion}
AppVerName={#AppDisplayName} {#AppVersion}
AppPublisher={#AppPublisher}
AppPublisherURL=https://github.com/Thorium234/HesabuDeskPro
AppSupportURL=https://github.com/Thorium234/HesabuDeskPro/releases
AppUpdatesURL=https://github.com/Thorium234/HesabuDeskPro/releases
DefaultDirName={autopf}\{#AppName}
DefaultGroupName={#AppDisplayName}
UninstallDisplayName={#AppDisplayName}
UninstallDisplayIcon={app}\{#AppExe}
OutputDir=target\installer-output
OutputBaseFilename=HesabuDeskPro_Setup_v{#AppVersion}
SetupIconFile=src\main\resources\icon.ico
LicenseFile=src\main\installer\eula.rtf
WizardStyle=modern
PrivilegesRequired=admin
ArchitecturesInstallIn64BitMode=x64compatible
MinVersion=10.0
Compression=lzma2/max
SolidCompression=yes
LZMANumBlockThreads=4
CloseApplications=yes
DisableDirPage=no
DisableProgramGroupPage=yes
ShowLanguageDialog=no

[Tasks]
Name: "desktopicon"; Description: "{cm:CreateDesktopIcon}"; \
    GroupDescription: "{cm:AdditionalIcons}"

[Files]
; The complete jpackage app-image: application JARs, dependency JARs,
; JavaFX native DLLs and the bundled JRE (runtime\) â€” end users need no Java.
Source: "target\app-image\{#AppName}\*"; \
    DestDir: "{app}"; \
    Flags: ignoreversion recursesubdirs createallsubdirs

[Icons]
Name: "{group}\{#AppDisplayName}"; Filename: "{app}\{#AppExe}"
Name: "{group}\Uninstall {#AppDisplayName}"; Filename: "{uninstallexe}"
Name: "{autodesktop}\{#AppDisplayName}"; Filename: "{app}\{#AppExe}"; Tasks: desktopicon

[Run]
; Creates the final "Completed Setup" screen with the launch checkbox
; (checked by default). Finish starts the JavaFX dashboard immediately.
; Do NOT add skipifsilent: the in-app updater runs this installer silently,
; and this entry is what restarts the newly installed version afterwards.
; runasoriginaluser keeps the restarted app at normal user rights.
Filename: "{app}\{#AppExe}"; \
    Description: "{cm:LaunchProgram,{#AppDisplayName}}"; \
    Flags: nowait postinstall runasoriginaluser

; NOTE: Uninstall preserves user data â€” the SQLite database lives under
; %APPDATA% and is intentionally left in place when the app is removed.
