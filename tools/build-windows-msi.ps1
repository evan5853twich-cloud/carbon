param(
  [Parameter(Mandatory = $true)] [string] $StageDir,
  [Parameter(Mandatory = $true)] [string] $Wxs,
  [Parameter(Mandatory = $true)] [string] $Output,
  [string] $WixExe = 'wix.exe',
  [string] $DotnetRoot
)

$ErrorActionPreference = 'Stop'
if ($DotnetRoot) {
  $env:DOTNET_ROOT = $DotnetRoot
}

& $WixExe build -arch x64 $Wxs -d "StageDir=$StageDir" -o $Output
if ($LASTEXITCODE -ne 0) {
  throw "wix build failed with exit code $LASTEXITCODE"
}
Get-Item -LiteralPath $Output | Select-Object FullName, Length | Format-Table -AutoSize | Out-String
