# Windows: full desktop JDK 21+, Maven, Python 3; MSI/EXE additionally need WiX.
param([ValidateSet("app-image", "msi", "exe")][string]$Type="app-image", [switch]$WithSoundfont)
$ErrorActionPreference = "Stop"
Push-Location $PSScriptRoot
try {
    $options = @("tools/package_composer.py", $Type)
    if ($WithSoundfont) { $options += "--with-soundfont" }
    if (Get-Command py -ErrorAction SilentlyContinue) {
        & py -3 @options
    } else {
        & python @options
    }
    if ($LASTEXITCODE -ne 0) { throw "Composer packaging failed (exit $LASTEXITCODE)." }
} finally { Pop-Location }
