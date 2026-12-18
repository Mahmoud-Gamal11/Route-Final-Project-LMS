param(
    [Parameter(Mandatory = $true)]
    [ValidateSet("lms", "notification")]
    [string]$Service
)

$ErrorActionPreference = "Stop"
$Root = Split-Path -Parent $PSScriptRoot
$env:JAVA_HOME = "C:\Users\Mahmoud\.jdks\temurin-21.0.12"
$env:Path = "$env:JAVA_HOME\bin;C:\Program Files\Apache\maven\apache-maven-3.9.16\bin;$env:Path"

$envFile = Join-Path $Root ".env"
if (Test-Path $envFile) {
    Get-Content $envFile | ForEach-Object {
        if ($_ -match '^\s*([^#=]+?)\s*=\s*(.*)\s*$') {
            [System.Environment]::SetEnvironmentVariable($matches[1], $matches[2], "Process")
        }
    }
}

$serviceDir = if ($Service -eq "lms") { "lms-service" } else { "notification-service" }
Set-Location (Join-Path $Root $serviceDir)
mvn spring-boot:run
