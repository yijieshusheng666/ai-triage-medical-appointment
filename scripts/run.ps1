param([ValidateRange(1, 65535)][int]$Port = 8081)
$ErrorActionPreference = "Stop"
Push-Location (Split-Path -Parent $PSScriptRoot)
try {
    $java = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME "bin/java.exe" } else { (Get-Command java).Source }
    & mvn package
    if ($LASTEXITCODE -ne 0) { throw "Maven build failed. Check JAVA_HOME and Maven." }
    Write-Host "URL http://127.0.0.1:$Port/  |  Local demo credentials in keys/accounts.properties"
    & $java -jar target/ai-triage-1.0.0.jar "--server.port=$Port"
    if ($LASTEXITCODE -ne 0) { throw "Application stopped with exit code $LASTEXITCODE." }
} finally {
    Pop-Location
}
