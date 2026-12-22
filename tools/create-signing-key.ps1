# SPDX-License-Identifier: CC-BY-NC-SA-4.0
# Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
#
# Creates the private signing key of the app GMZ Connect once, for the maintainer of this repository:
#   - the key and signing.properties (for local builds) in %USERPROFILE%\.gmz
#   - the four repository secrets for the workflow "Release app"
# The password is random. It is not shown and not passed on a command line, so it can't end up in a history or log.
# Details: docs/RELEASE.md
#
#   powershell -ExecutionPolicy Bypass -File tools\create-signing-key.ps1
#   powershell -ExecutionPolicy Bypass -File tools\create-signing-key.ps1 -SecretsOnly    only sets the secrets again

#Requires -Version 5.1
[CmdletBinding()]
param(
    [string]$Repository = 'marvinramm/GMZ-Geiger-Counter',
    [switch]$SecretsOnly
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version 2

$Alias = 'gmz'
$Folder = Join-Path $env:USERPROFILE '.gmz'
$Keystore = Join-Path $Folder 'gmz-release.keystore'
$Properties = Join-Path $Folder 'signing.properties'

function Stop-Script([string]$Message) {
    Write-Host ''
    Write-Host $Message -ForegroundColor Red
    exit 1
}

function Find-Program([string]$Name, [string[]]$Folders, [string]$Hint) {
    $command = Get-Command "$Name.exe" -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($command) { return $command.Path }
    foreach ($f in $Folders) {
        if ($f -and (Test-Path (Join-Path $f "$Name.exe"))) { return (Join-Path $f "$Name.exe") }
    }
    Stop-Script "$Name wurde nicht gefunden. $Hint"
}

# Runs a program. Secret values are only passed through its standard input or its own environment.
function Invoke-Program([string]$File, [string[]]$Arguments, [string]$InputText = '', [hashtable]$Environment = @{}) {
    $info = New-Object System.Diagnostics.ProcessStartInfo
    $info.FileName = $File
    $info.Arguments = ($Arguments | ForEach-Object { if ($_ -match '[\s,]') { '"' + $_ + '"' } else { $_ } }) -join ' '
    $info.UseShellExecute = $false
    $info.CreateNoWindow = $true
    $info.RedirectStandardInput = $true
    $info.RedirectStandardOutput = $true
    $info.RedirectStandardError = $true
    foreach ($name in $Environment.Keys) { $info.EnvironmentVariables[$name] = $Environment[$name] }
    # Otherwise .NET writes a byte order mark in front of the input if the console uses UTF-8
    try { [Console]::InputEncoding = New-Object System.Text.UTF8Encoding($false) } catch { }

    $process = [System.Diagnostics.Process]::Start($info)
    $output = $process.StandardOutput.ReadToEndAsync()
    $errors = $process.StandardError.ReadToEndAsync()
    if ($InputText) {
        $bytes = [System.Text.Encoding]::ASCII.GetBytes($InputText)
        $process.StandardInput.BaseStream.Write($bytes, 0, $bytes.Length)
        $process.StandardInput.BaseStream.Flush()
    }
    $process.StandardInput.Close()
    $process.WaitForExit()
    [pscustomobject]@{ ExitCode = $process.ExitCode; Output = $output.Result; Errors = $errors.Result }
}

function New-Password([int]$Length) {
    $characters = 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789'
    $random = [System.Security.Cryptography.RandomNumberGenerator]::Create()
    try {
        $password = New-Object System.Text.StringBuilder
        $byte = New-Object byte[] 1
        while ($password.Length -lt $Length) {
            $random.GetBytes($byte)
            # 248 = 4 * 62, larger values would make some characters more likely
            if ($byte[0] -lt 248) { [void]$password.Append($characters[$byte[0] % 62]) }
        }
        $password.ToString()
    } finally { $random.Dispose() }
}

function Protect-Folder([string]$Path) {
    $user = [System.Security.Principal.WindowsIdentity]::GetCurrent().User
    $rule = New-Object System.Security.AccessControl.FileSystemAccessRule($user, 'FullControl', 'ContainerInherit, ObjectInherit', 'None', 'Allow')
    $acl = New-Object System.Security.AccessControl.DirectorySecurity
    $acl.SetAccessRuleProtection($true, $false)  # nothing inherited from the user folder
    $acl.AddAccessRule($rule)
    (Get-Item -LiteralPath $Path -Force).SetAccessControl($acl)
}

function Read-Properties([string]$Path) {
    $values = @{}
    foreach ($line in [System.IO.File]::ReadAllLines($Path)) {
        if ($line -match '^\s*([^#=\s]+)\s*=\s*(.*?)\s*$') { $values[$Matches[1]] = $Matches[2] }
    }
    $values
}

# --- Checks, nothing is changed yet ---

$gh = Find-Program 'gh' @("$env:ProgramFiles\GitHub CLI") 'Bitte die GitHub CLI installieren: https://cli.github.com'
$javaFolder = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin' } else { '' }
$keytool = Find-Program 'keytool' @($javaFolder, "$env:ProgramFiles\Android\Android Studio\jbr\bin") 'Es gehört zu Java (JDK 17) und zu Android Studio.'

$exists = (Test-Path -LiteralPath $Keystore) -or (Test-Path -LiteralPath $Properties)
if ($exists -and -not $SecretsOnly) {
    Stop-Script @"
In $Folder gibt es schon einen Schlüssel. Er wird nicht überschrieben, und es wurde nichts geändert.
Mit einem neuen Schlüssel könnte niemand die installierte App aktualisieren.
Um nur die Secrets auf GitHub noch einmal zu setzen: das Skript mit -SecretsOnly starten.
"@
}
if ($SecretsOnly -and -not ((Test-Path -LiteralPath $Keystore) -and (Test-Path -LiteralPath $Properties))) {
    Stop-Script "In $Folder fehlt gmz-release.keystore oder signing.properties. Bitte den Ordner aus der Sicherung wiederherstellen."
}

if ((Invoke-Program $gh @('auth', 'status')).ExitCode -ne 0) {
    Stop-Script 'Du bist bei der GitHub CLI nicht angemeldet. Bitte zuerst "gh auth login" ausführen.'
}
$list = Invoke-Program $gh @('secret', 'list', '--repo', $Repository)
if ($list.ExitCode -ne 0) {
    Stop-Script "Kein Zugriff auf die Secrets von ${Repository}:`n$($list.Errors)"
}
if (-not $SecretsOnly -and $list.Output -match '(?m)^GMZ_KEYSTORE_BASE64\b') {
    Stop-Script @"
In $Repository ist schon ein Schlüssel als Secret hinterlegt, aber auf diesem Computer fehlt er.
Bitte den Ordner .gmz aus der Sicherung nach $Folder kopieren. Es wurde nichts geändert.
Nur wenn noch nie eine App mit diesem Schlüssel veröffentlicht wurde: das Secret GMZ_KEYSTORE_BASE64 auf GitHub löschen
und das Skript noch einmal starten.
"@
}

# --- Key ---

if (-not $SecretsOnly) {
    Write-Host "Erstelle den Schlüssel in $Folder ..."
    [void](New-Item -ItemType Directory -Path $Folder -Force)
    Protect-Folder $Folder

    $password = New-Password 40
    $result = Invoke-Program $keytool @('-genkeypair', '-keystore', $Keystore, '-storetype', 'PKCS12', '-alias', $Alias, '-keyalg', 'RSA',
        '-keysize', '4096', '-validity', '10000', '-dname', 'CN=GMZ Connect, O=Marvin Ramm',
        '-storepass:env', 'GMZ_NEW_PASSWORD', '-keypass:env', 'GMZ_NEW_PASSWORD') -Environment @{ GMZ_NEW_PASSWORD = $password }
    if ($result.ExitCode -ne 0 -or -not (Test-Path -LiteralPath $Keystore)) {
        if (Test-Path -LiteralPath $Keystore) { Remove-Item -LiteralPath $Keystore }
        Stop-Script "keytool konnte den Schlüssel nicht erstellen:`n$($result.Output)$($result.Errors)"
    }
    # Without a byte order mark, Java would read it as part of the first name
    [System.IO.File]::WriteAllText($Properties,
        "storeFile=gmz-release.keystore`nstorePassword=$password`nkeyAlias=$Alias`nkeyPassword=$password`n",
        (New-Object System.Text.UTF8Encoding($false)))
    $password = $null
}

$values = Read-Properties $Properties
foreach ($name in 'storePassword', 'keyAlias', 'keyPassword') {
    if (-not $values[$name]) { Stop-Script "In $Properties fehlt $name." }
}
$check = Invoke-Program $keytool @('-list', '-keystore', $Keystore, '-alias', $values['keyAlias'], '-storepass:env', 'GMZ_NEW_PASSWORD') `
    -Environment @{ GMZ_NEW_PASSWORD = $values['storePassword'] }
if ($check.ExitCode -ne 0) { Stop-Script "Der Schlüssel in $Folder lässt sich mit signing.properties nicht öffnen. Die Secrets wurden nicht geändert." }

# --- Secrets ---

$secrets = [ordered]@{
    GMZ_KEYSTORE_BASE64   = [Convert]::ToBase64String([System.IO.File]::ReadAllBytes($Keystore))
    GMZ_KEYSTORE_PASSWORD = $values['storePassword']
    GMZ_KEY_ALIAS         = $values['keyAlias']
    GMZ_KEY_PASSWORD      = $values['keyPassword']
}
foreach ($name in $secrets.Keys) {
    Write-Host "Setze das Secret $name ..."
    $result = Invoke-Program $gh @('secret', 'set', $name, '--repo', $Repository) -InputText $secrets[$name]
    if ($result.ExitCode -ne 0) {
        Stop-Script "GitHub hat das Secret $name nicht angenommen:`n$($result.Errors)`nDer Schlüssel ist gespeichert. Bitte das Skript mit -SecretsOnly noch einmal starten."
    }
}

Write-Host ''
Write-Host 'Fertig.' -ForegroundColor Green
Write-Host @"

Der Schlüssel liegt in $Folder
und als Secret in $Repository. GitHub zeigt Secrets nie wieder an, von dort bekommst du ihn also nicht zurück.

WICHTIG: Sichere jetzt den ganzen Ordner .gmz, zum Beispiel auf einem USB-Stick oder in einem Passwortmanager.
Android installiert ein Update nur, wenn es mit demselben Schlüssel signiert ist. Geht der Schlüssel verloren, kann
niemand mehr Updates für die installierte App machen. Dann müssten alle die App löschen und neu installieren.

Gib den Ordner nicht weiter und lade ihn nirgends öffentlich hoch. Wer ihn hat, kann gefälschte Updates erstellen.
"@
