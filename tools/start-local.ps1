param(
    [string]$JavaHome = $env:JAVA_HOME,
    [string]$MavenHome = $env:MAVEN_HOME,
    [int]$Port = 8091,
    [switch]$SkipBuild,
    [switch]$NoBrowser,
    [switch]$Stop
)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$runtime = Join-Path $root 'AI-Agent-Scaffold-app\target\local-run'
$pidFile = Join-Path $runtime 'server.pid'

if ($Stop) {
    if (Test-Path -LiteralPath $pidFile) {
        $serverId = [int][IO.File]::ReadAllText($pidFile)
        $process = Get-CimInstance Win32_Process -Filter "ProcessId=$serverId" -ErrorAction SilentlyContinue
        # 防止 PID 被复用后误停其他 Java 程序。
        if ($process -and $process.CommandLine -like '*AI-Agent-Scaffold-app.jar*' -and ($process.CommandLine -like '*spring.profiles.active=dev*' -or $process.CommandLine -like '*spring.profiles.active=local*')) {
            Stop-Process -Id $serverId
            Write-Host "Local server stopped: $serverId"
        } else { Write-Host 'The recorded local server is not running.' }
    }
    return
}

if (Get-NetTCPConnection -LocalPort $Port -State Listen -ErrorAction SilentlyContinue) {
    throw "Port $Port is already in use. Choose another with -Port."
}

$java = if ($JavaHome) { Join-Path $JavaHome 'bin\java.exe' } else { (Get-Command java -ErrorAction Stop).Source }
if (!(Test-Path -LiteralPath $java)) { throw 'Set JAVA_HOME to Java 17, or pass -JavaHome.' }
$oldJavaHome = $env:JAVA_HOME
$oldKey = $env:AI_API_KEY
$oldWebRoot = $env:AI_WEB_ROOT
try {
    $env:JAVA_HOME = Split-Path -Parent (Split-Path -Parent $java)
    if ([string]::IsNullOrWhiteSpace($env:AI_API_KEY)) {
        # 密钥只进入当前进程及子进程环境，不写入脚本、命令行或配置文件。
        $secureKey = Read-Host 'Model API Key' -AsSecureString
        $pointer = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($secureKey)
        try { $env:AI_API_KEY = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($pointer) }
        finally { [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($pointer) }
    }
    if ([string]::IsNullOrWhiteSpace($env:AI_API_KEY)) { throw 'Model API Key is required.' }

    if (!$SkipBuild) {
        $maven = if ($MavenHome) { Join-Path $MavenHome 'bin\mvn.cmd' } else { (Get-Command mvn.cmd -ErrorAction Stop).Source }
        Push-Location $root
        try {
            & $maven -pl AI-Agent-Scaffold-app -am '-DskipTests=true' package
            if ($LASTEXITCODE -ne 0) { throw 'Build failed.' }
        } finally { Pop-Location }
    }

    $jar = Join-Path $root 'AI-Agent-Scaffold-app\target\AI-Agent-Scaffold-app.jar'
    if (!(Test-Path -LiteralPath $jar)) { throw 'Application JAR not found. Run without -SkipBuild.' }
    New-Item -ItemType Directory -Path $runtime -Force | Out-Null
    $webRoot = (Join-Path $root 'docs\dev-ops\nginx\html') + [IO.Path]::DirectorySeparatorChar
    $env:AI_WEB_ROOT = ([Uri]$webRoot).AbsoluteUri
    $outLog = Join-Path $runtime 'server.out.log'
    $errorLog = Join-Path $runtime 'server.err.log'
    # 沿用项目原有 dev -> only-one-agent.yml，不再创建另一套智能体配置。
    $server = Start-Process -FilePath $java -ArgumentList @('-jar', ('"' + $jar + '"'), '--spring.profiles.active=dev', "--server.port=$Port") -WorkingDirectory $root -WindowStyle Hidden -PassThru -RedirectStandardOutput $outLog -RedirectStandardError $errorLog
    [IO.File]::WriteAllText($pidFile, [string]$server.Id)
    $url = "http://127.0.0.1:$Port"
    $ready = $false
    for ($i = 0; $i -lt 60; $i++) {
        Start-Sleep -Seconds 1
        $server.Refresh()
        if ($server.HasExited) { throw "Server exited. See $outLog and $errorLog" }
        try {
            $result = Invoke-RestMethod "$url/api/v1/query_ai_agent_config_list" -TimeoutSec 2
            if ($result.code -eq '0000') { $ready = $true; break }
        } catch { }
    }
    if (!$ready) {
        Stop-Process -Id $server.Id -ErrorAction SilentlyContinue
        throw "Server startup timed out. See $outLog"
    }
    Write-Host "Local URL: $url/login.html"
    Write-Host "Process ID: $($server.Id)"
    Write-Host "Logs: $runtime"
    Write-Host 'Demo login: admin / admin'
    if (!$NoBrowser) { Start-Process "$url/login.html" }
} finally {
    $env:JAVA_HOME = $oldJavaHome
    $env:AI_API_KEY = $oldKey
    $env:AI_WEB_ROOT = $oldWebRoot
}
