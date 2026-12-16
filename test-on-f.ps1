[CmdletBinding(PositionalBinding = $false)]
param(
    [string] $RunRoot = 'F:\PirateMaps-Test',

    [Parameter(ValueFromRemainingArguments)]
    [string[]] $Tasks = @('build')
)

$ErrorActionPreference = 'Stop'
$pirateTestRoot = [IO.Path]::GetFullPath($RunRoot)
if (-not $pirateTestRoot.StartsWith('F:\', [StringComparison]::OrdinalIgnoreCase)) {
    throw 'A pasta de execução precisa ficar no disco F:.'
}
if (-not (Test-Path -LiteralPath 'F:\' -PathType Container)) {
    throw 'O disco F: precisa estar disponível para executar os testes.'
}

$pirateTemp = Join-Path $pirateTestRoot 'tmp'
$pirateGradle = 'F:\PirateMaps-Test\gradle'
$pirateProjectCache = Join-Path $pirateTestRoot 'project-cache'
New-Item -ItemType Directory -Force -Path $pirateTemp, $pirateGradle, $pirateProjectCache | Out-Null
$priorEnvironment = @{}
foreach ($name in @('TEMP', 'TMP', 'GRADLE_USER_HOME', 'JAVA_TOOL_OPTIONS')) {
    $priorEnvironment[$name] = [Environment]::GetEnvironmentVariable($name, 'Process')
}

Push-Location -LiteralPath $PSScriptRoot
try {
    $env:TEMP = $pirateTemp
    $env:TMP = $pirateTemp
    $env:GRADLE_USER_HOME = $pirateGradle
    $env:JAVA_TOOL_OPTIONS = ('{0} -Djava.io.tmpdir="{1}"' -f $env:JAVA_TOOL_OPTIONS, $pirateTemp).Trim()
    & .\gradlew.bat --no-daemon --project-cache-dir $pirateProjectCache "-PpirateTestRoot=$pirateTestRoot" @Tasks
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
} finally {
    Pop-Location
    foreach ($name in $priorEnvironment.Keys) {
        [Environment]::SetEnvironmentVariable($name, $priorEnvironment[$name], 'Process')
    }
}
