param(
    # Portable app image produced by package-windows.ps1 (contains Tetherolide.exe).
    [string]$AppImageDirectory = "target/dist/Tetherolide",
    [string]$Version = "verify",
    [int]$StartupTimeoutSeconds = 90,
    [switch]$KeepTemporary
)

$ErrorActionPreference = 'Stop'

$script:RepoRoot = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
$script:Installer = Join-Path $script:RepoRoot "scripts/package/install-windows.ps1"
$script:ParityScript = Join-Path $script:RepoRoot "scripts/package/verify-install-parity.ps1"

# Headless checks run inside the installed app's own runtime and jars.
$script:HelperSource = @'
import com.tetherolide.app.AppState;
import com.tetherolide.domain.Conversation;
import com.tetherolide.mcp.McpServerConfig;
import com.tetherolide.plugin.PluginDescriptor;
import com.tetherolide.security.CredentialStore;
import com.tetherolide.security.CredentialStoreFactory;
import com.tetherolide.storage.BackupService;
import com.tetherolide.storage.ConversationRepository;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.Iterator;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

public final class InstalledModeCheck {

    private InstalledModeCheck() {
    }

    public static void main(String[] args) throws Exception {
        Path data = Paths.get(args[0]);
        Path work = Paths.get(args[1]);
        String secret = args[2];

        String exported;
        int schemaVersion;
        AppState state = AppState.create(data);
        try {
            try (Connection connection = state.getDatabase().connection();
                    Statement statement = connection.createStatement();
                    ResultSet rows = statement.executeQuery("SELECT MAX(version) FROM schema_version")) {
                check(rows.next() && rows.getInt(1) > 0, "database created and migrated");
                schemaVersion = rows.getInt(1);
            }

            CredentialStore credentials = CredentialStoreFactory.create(
                data.resolve("credentials"), state.getSettings());
            credentials.store("verify/installed-mode", secret);
            check(secret.equals(credentials.read("verify/installed-mode")),
                "credential reference stored and read back");
            check(!containsPlaintext(data.resolve("credentials"), secret),
                "credential secret is not stored in plaintext");

            List<PluginDescriptor> plugins = state.getPlugins().getDescriptors();
            check(plugins.size() == 1 && "verify-plugin".equals(plugins.get(0).getManifest().getId()),
                "plugin manifest loaded from the data directory");
            Path trustFile = state.getPlugins().getTrustStore().getFile();
            check(trustFile.equals(data.resolve("plugin-trust.json")),
                "plugin trust store lives in the data directory");
            Path pluginManifest = data.resolve("plugins").resolve("verify-plugin.json");
            check(Files.isRegularFile(pluginManifest),
                "plugin manifest is read from the data directory");

            McpServerConfig mcp = new McpServerConfig();
            mcp.setId("verify-mcp");
            mcp.setName("Verification MCP");
            mcp.setCommand("verify-mcp");
            mcp.setTransport("stdio");
            mcp.setTrusted(true);
            mcp.setEnabled(false);
            state.getMcp().addOrUpdate(mcp);
            Path mcpConfig = data.resolve("mcp-servers.json");
            check(Files.isRegularFile(mcpConfig), "MCP config stored under the data directory");
            check(state.getMcp().configs().size() == 1,
                "MCP config reloads from the data directory");

            System.out.println("PARITY data.dir="
                + (state.getDataDirectory().equals(data) ? "same" : "different"));
            System.out.println("PARITY schema.version=" + schemaVersion);
            System.out.println("PARITY plugin.trust=" + relative(data, trustFile));
            System.out.println("PARITY plugin.manifest=" + relative(data, pluginManifest));
            System.out.println("PARITY mcp.config=" + relative(data, mcpConfig));

            Conversation conversation = new Conversation();
            conversation.setTitle("installed-mode verification");
            new ConversationRepository(state.getDatabase()).save(conversation);
            exported = state.getConversationExporter().export(conversation.getId());
            check(exported.contains("tetherolide-conversation"), "conversation exported");

            BackupService backups = state.getBackups();
            Path backup = backups.backup(work.resolve("backups"));
            backups.verify(backup);
            Path restored = work.resolve("restored");
            backups.restore(backup, restored);
            check(Files.isRegularFile(restored.resolve("tetherolide.mv.db")),
                "backup restored into a separate target");
        } finally {
            state.close();
        }

        AppState restoredState = AppState.create(work.resolve("restored"));
        try {
            UUID imported = restoredState.getConversationExporter().importConversation(exported);
            Conversation found = new ConversationRepository(restoredState.getDatabase()).find(imported);
            check(found != null && "installed-mode verification".equals(found.getTitle()),
                "exported conversation imported into the restored database");
        } finally {
            restoredState.close();
        }
        System.out.println("INSTALLED MODE DATA CHECKS OK");
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new IllegalStateException("CHECK FAILED: " + message);
        }
        System.out.println("CHECK ok: " + message);
    }

    private static String relative(Path root, Path child) {
        return root.toAbsolutePath().relativize(child.toAbsolutePath()).toString()
            .replace('\\', '/');
    }

    private static boolean containsPlaintext(Path root, String secret) throws IOException {
        byte[] needle = secret.getBytes(StandardCharsets.UTF_8);
        try (Stream<Path> paths = Files.walk(root)) {
            Iterator<Path> iterator = paths.filter(Files::isRegularFile).iterator();
            while (iterator.hasNext()) {
                byte[] content = Files.readAllBytes(iterator.next());
                if (indexOf(content, needle) >= 0) {
                    return true;
                }
            }
        }
        return false;
    }

    private static int indexOf(byte[] content, byte[] needle) {
        for (int start = 0; start + needle.length <= content.length; start++) {
            boolean matches = true;
            for (int offset = 0; offset < needle.length; offset++) {
                if (content[start + offset] != needle[offset]) {
                    matches = false;
                    break;
                }
            }
            if (matches) {
                return start;
            }
        }
        return -1;
    }
}
'@

function Resolve-Location([string]$path) {
    if ([IO.Path]::IsPathRooted($path)) { return [IO.Path]::GetFullPath($path) }
    return [IO.Path]::GetFullPath((Join-Path $script:RepoRoot $path))
}

function Write-Step([string]$Message) {
    Write-Host ""
    Write-Host "== $Message"
}

function Invoke-ChildScript([string]$Path, [string[]]$Arguments) {
    $shell = Join-Path $PSHOME "pwsh.exe"
    if (-not (Test-Path -LiteralPath $shell -PathType Leaf)) {
        $shell = (Get-Command powershell -ErrorAction Stop).Source
    }
    $output = & $shell -NoProfile -ExecutionPolicy Bypass -File $Path @Arguments 2>&1
    $code = $LASTEXITCODE
    foreach ($line in @($output)) { Write-Host $line }
    if ($code -ne 0) {
        throw "Script failed with exit code $code`: $Path $($Arguments -join ' ')"
    }
}

function Start-And-WaitForDatabase([string]$Exe, [string]$DataDirectory, [string]$AppData, [string]$Label) {
    $expectedDirectory = if ($DataDirectory) { $DataDirectory } else { Join-Path $AppData "Tetherolide" }
    # Pre-create the preferred directory so the legacy ~/.tetherolide fallback never applies.
    New-Item -ItemType Directory -Force -Path $expectedDirectory | Out-Null
    $database = Join-Path $expectedDirectory "tetherolide.mv.db"
    $stdout = Join-Path $script:LogDirectory "$Label.out.log"
    $stderr = Join-Path $script:LogDirectory "$Label.err.log"
    $argumentList = @()
    if ($DataDirectory) { $argumentList += "--data-dir=`"$DataDirectory`"" }

    $savedAppData = $env:APPDATA
    $savedPassphrase = $env:TETHEROLIDE_DB_PASSPHRASE
    try {
        $env:APPDATA = $AppData
        # why: a fresh data directory prompts for a passphrase when the OS vault is
        # unavailable (for example in an unattended verification run); a known
        # passphrase keeps the launch deterministic without touching the vault.
        $env:TETHEROLIDE_DB_PASSPHRASE = $script:DatabasePassphrase
        $startArguments = @{
            FilePath               = $Exe
            PassThru               = $true
            RedirectStandardOutput = $stdout
            RedirectStandardError  = $stderr
        }
        if ($argumentList.Count -gt 0) { $startArguments.ArgumentList = $argumentList }
        $process = Start-Process @startArguments
    } finally {
        $env:APPDATA = $savedAppData
        $env:TETHEROLIDE_DB_PASSPHRASE = $savedPassphrase
    }

    $deadline = (Get-Date).AddSeconds($StartupTimeoutSeconds)
    try {
        while ((Get-Date) -lt $deadline) {
            if ($process.HasExited) { break }
            if ((Test-Path -LiteralPath $database -PathType Leaf) -and
                (Get-Item -LiteralPath $database).Length -gt 0) {
                break
            }
            Start-Sleep -Milliseconds 500
        }
        if ($process.HasExited) {
            $log = @(Get-Content -LiteralPath $stdout, $stderr -Raw -ErrorAction SilentlyContinue) -join "`n"
            throw "The app exited before creating its database ($Label, $Exe).`n$log"
        }
        if (-not ((Test-Path -LiteralPath $database -PathType Leaf) -and
                (Get-Item -LiteralPath $database).Length -gt 0)) {
            throw "Timed out after $StartupTimeoutSeconds s waiting for a non-empty $database ($Label)."
        }
        Write-Host "PASS: $Label started and created $database"
    } finally {
        if (-not $process.HasExited) {
            Stop-Process -Id $process.Id -Force -ErrorAction SilentlyContinue
            $process.WaitForExit(10000) | Out-Null
        }
    }
}

$source = Resolve-Location $AppImageDirectory
if (-not (Test-Path -LiteralPath (Join-Path $source "Tetherolide.exe") -PathType Leaf)) {
    throw "App image is missing Tetherolide.exe: $source. Build it with scripts/package/package-windows.ps1 first."
}

$tempRoot = Join-Path $env:TEMP ("tetherolide-installed-mode-" + [guid]::NewGuid().ToString('N').Substring(0, 8))
$installRoot = Join-Path $tempRoot "install"
$familyDirectory = Join-Path $installRoot "Tetherolide"
$installedDirectory = Join-Path $familyDirectory $Version
$installedExe = Join-Path $installedDirectory "Tetherolide.exe"
$dataRoot = Join-Path $tempRoot "data"
$workDirectory = Join-Path $tempRoot "work"
$script:LogDirectory = Join-Path $tempRoot "logs"
$script:DatabasePassphrase = [guid]::NewGuid().ToString('N')
New-Item -ItemType Directory -Force -Path $dataRoot, $workDirectory, $script:LogDirectory | Out-Null

$extensionKey = "HKCU:\Software\Classes\.tethel"
$progIdKey = "HKCU:\Software\Classes\Tetherolide.Conversation"
$associationBefore = [pscustomobject]@{
    Extension = (Test-Path -LiteralPath $extensionKey)
    ProgId    = (Test-Path -LiteralPath $progIdKey)
}

Write-Host "Repo:      $script:RepoRoot"
Write-Host "App image: $source"
Write-Host "Temp root: $tempRoot"

try {
    Write-Step "Install into a temporary per-user root"
    Invoke-ChildScript $script:Installer @(
        "-AppImageDirectory", $source,
        "-InstallRoot", $installRoot,
        "-Version", $Version,
        "-SkipShellIntegration")
    if (-not (Test-Path -LiteralPath $installedExe -PathType Leaf)) {
        throw "Installer did not produce $installedExe"
    }
    Invoke-ChildScript $script:Installer @(
        "-AppImageDirectory", $source,
        "-InstallRoot", $installRoot,
        "-Version", $Version,
        "-SkipShellIntegration",
        "-VerifyOnly")

    Write-Step "Compare the installed tree with the portable app image"
    Invoke-ChildScript $script:ParityScript @(
        "-PortableImage", $source,
        "-InstalledDirectory", $installedDirectory)

    Write-Step "Compare data-directory behavior: installed versus portable"
    $portableExe = Join-Path $source "Tetherolide.exe"
    foreach ($mode in @(
            @{ Label = "installed"; Exe = $installedExe },
            @{ Label = "portable"; Exe = $portableExe })) {
        $base = Join-Path $tempRoot ("launch-" + $mode.Label)
        New-Item -ItemType Directory -Force -Path $base | Out-Null
        $appDataDefault = Join-Path $base "appdata-default"
        Start-And-WaitForDatabase $mode.Exe $null $appDataDefault "$($mode.Label)-default"
        $appDataOverride = Join-Path $base "appdata-override"
        $overrideDirectory = Join-Path $base "override-data"
        Start-And-WaitForDatabase $mode.Exe $overrideDirectory $appDataOverride "$($mode.Label)-override"
        if (Test-Path -LiteralPath (Join-Path $appDataOverride "Tetherolide/tetherolide.mv.db")) {
            throw "$($mode.Label): --data-dir did not win over the OS app-data location"
        }
    }

    Write-Step "Drive data checks against the installed and portable applications (headless helper)"
    $installedJava = Join-Path $installedDirectory "runtime/bin/java.exe"
    $installedJars = Join-Path $installedDirectory "app"
    $portableJava = Join-Path $source "runtime/bin/java.exe"
    $portableJars = Join-Path $source "app"
    foreach ($candidate in @(
            @{ Path = $installedJava; Kind = 'Leaf' },
            @{ Path = $installedJars; Kind = 'Container' },
            @{ Path = $portableJava; Kind = 'Leaf' },
            @{ Path = $portableJars; Kind = 'Container' })) {
        if (-not (Test-Path -LiteralPath $candidate.Path -PathType $candidate.Kind)) {
            throw "Runtime artifact is missing: $($candidate.Path)"
        }
    }

    function New-PluginFixture([string]$DataDirectory) {
        $pluginDirectory = Join-Path $DataDirectory "plugins"
        New-Item -ItemType Directory -Force -Path $pluginDirectory | Out-Null
        $pluginEntrypoint = Join-Path $pluginDirectory "verify-plugin.cmd"
        Set-Content -LiteralPath $pluginEntrypoint -Value "@echo off`r`nexit /b 0" -NoNewline
        $pluginHash = (Get-FileHash -Algorithm SHA256 -LiteralPath $pluginEntrypoint).Hash.ToLowerInvariant()
        $pluginManifest = [ordered]@{
            id              = "verify-plugin"
            name            = "Verification plugin"
            version         = "1.0.0"
            protocolVersion = "1"
            capabilities    = @()
            permissions     = @()
            executable      = "verify-plugin.cmd"
            entrypoint      = "verify-plugin.cmd"
            arguments       = @()
            dependencies    = @()
            publisher       = "verification"
            license         = "none"
            integrity       = $pluginHash
            trusted         = $false
            transport       = "stdio"
            endpoint        = ""
        } | ConvertTo-Json -Compress
        Set-Content -LiteralPath (Join-Path $pluginDirectory "verify-plugin.json") -Value $pluginManifest
    }

    $secret = [guid]::NewGuid().ToString('N') + [guid]::NewGuid().ToString('N')
    $passphrase = [guid]::NewGuid().ToString('N')
    # why: PowerShell variable names are case-insensitive, so this path must not
    # collide with $script:HelperSource, which holds the Java source text.
    $helperSourceFile = Join-Path $tempRoot "InstalledModeCheck.java"
    $helperClasses = Join-Path $tempRoot "helper-classes"
    New-Item -ItemType Directory -Force -Path $helperClasses | Out-Null
    Set-Content -LiteralPath $helperSourceFile -Value $script:HelperSource -Encoding utf8

    $javac = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME "bin/javac.exe" } else {
        (Get-Command javac -ErrorAction Stop).Source
    }
    $installedClasspath = Join-Path $installedJars "*"
    & $javac -d $helperClasses -cp $installedClasspath --release 17 $helperSourceFile
    if ($LASTEXITCODE -ne 0) { throw "Compiling the installed-mode helper failed." }

    $parityMarkers = @{}
    foreach ($mode in @(
            @{ Label = "installed"; Java = $installedJava; Jars = $installedJars },
            @{ Label = "portable"; Java = $portableJava; Jars = $portableJars })) {
        $modeData = Join-Path $tempRoot ("runtime-data-" + $mode.Label)
        $modeWork = Join-Path $tempRoot ("runtime-work-" + $mode.Label)
        New-Item -ItemType Directory -Force -Path $modeData, $modeWork | Out-Null
        New-PluginFixture $modeData

        $classpath = Join-Path $mode.Jars "*"
        $helperOutput = & $mode.Java `
            "-Dtetherolide.database.passphrase=$script:DatabasePassphrase" `
            "-Dtetherolide.credential-store=encrypted" `
            "-Dtetherolide.credential-passphrase=$passphrase" `
            "-cp" "$helperClasses;$classpath" `
            "InstalledModeCheck" $modeData $modeWork $secret 2>&1
        $helperCode = $LASTEXITCODE
        foreach ($line in @($helperOutput)) { Write-Host "[$($mode.Label)] $line" }
        if ($helperCode -ne 0) {
            throw "$($mode.Label) data checks failed with exit code $helperCode."
        }
        $parityMarkers[$mode.Label] = @(
            $helperOutput | Where-Object { "$_" -like "PARITY *" } |
                ForEach-Object { "$_".Trim() } | Sort-Object)
    }

    $differences = @(Compare-Object $parityMarkers["installed"] $parityMarkers["portable"])
    if ($differences.Count -gt 0) {
        $report = $differences | ForEach-Object { "  $($_.SideIndicator) $($_.InputObject)" }
        throw ("Runtime parity mismatch between installed and portable:`n" +
            ($report -join "`n"))
    }
    Write-Host "PASS: installed and portable runtime behavior match ($($parityMarkers['installed'].Count) markers)."

    Write-Step "Uninstall: app artifacts removed, user data preserved"
    $marker = Join-Path $dataRoot "preserve-me.txt"
    Set-Content -LiteralPath $marker -Value "user data"
    Invoke-ChildScript $script:Installer @(
        "-AppImageDirectory", $source,
        "-InstallRoot", $installRoot,
        "-Version", $Version,
        "-SkipShellIntegration",
        "-DataDirectory", $dataRoot,
        "-Uninstall")
    if (Test-Path -LiteralPath $installedDirectory) { throw "Uninstall left the application directory behind." }
    if (Test-Path -LiteralPath (Join-Path $familyDirectory "uninstall.ps1")) {
        throw "Uninstall left the uninstaller behind."
    }
    if (-not (Test-Path -LiteralPath $marker -PathType Leaf)) {
        throw "Uninstall removed user data without -PurgeData."
    }

    Write-Step "Uninstall with -PurgeData removes the data directory"
    Invoke-ChildScript $script:Installer @(
        "-AppImageDirectory", $source,
        "-InstallRoot", $installRoot,
        "-Version", $Version,
        "-SkipShellIntegration",
        "-DataDirectory", $dataRoot,
        "-Uninstall",
        "-PurgeData")
    if (Test-Path -LiteralPath $dataRoot) { throw "-PurgeData did not remove $dataRoot" }

    Write-Step "Shell integration was left untouched"
    $associationAfter = [pscustomobject]@{
        Extension = (Test-Path -LiteralPath $extensionKey)
        ProgId    = (Test-Path -LiteralPath $progIdKey)
    }
    if ($associationBefore.Extension -ne $associationAfter.Extension -or
        $associationBefore.ProgId -ne $associationAfter.ProgId) {
        throw "Installer changed HKCU file associations despite -SkipShellIntegration."
    }
    Write-Host "PASS: HKCU association keys unchanged."

    Write-Host ""
    Write-Host "VERIFY INSTALLED MODE OK"
}
finally {
    if ($KeepTemporary) {
        Write-Host "Kept temporary directory: $tempRoot"
    } elseif (Test-Path -LiteralPath $tempRoot) {
        Remove-Item -LiteralPath $tempRoot -Recurse -Force -ErrorAction SilentlyContinue
    }
}
