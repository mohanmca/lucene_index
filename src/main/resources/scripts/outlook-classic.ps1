<#
Reads mail from classic Outlook for the signed-in Windows user. It never sends, changes or deletes anything.

  check   Reports whether Outlook can be read, for a person to look at. Prints no mail.
          powershell -ExecutionPolicy RemoteSigned -File outlook-classic.ps1 -Folders "inbox;sentitems;Inbox/Projects"
  list    Writes the id and modification time of every message in the folders, as JSON lines.
  fetch   Reads "id|store" lines from standard input and writes those messages, as JSON lines.

Keep this file plain ASCII: Windows PowerShell misreads other characters in scripts without a byte order mark.
#>
param(
    [ValidateSet('check', 'list', 'fetch')] [string] $Mode = 'check',
    [string] $Folders = 'inbox;sentitems',
    [int] $SinceDays = 365,
    [object] $Outlook   # Only for tests: stands in for the real Outlook
)
$ErrorActionPreference = 'Stop'
$MaxBodyLength = 200000

# Escapes everything outside ASCII, so the console code page can't damage it
function Write-JsonLine($Value) {
    $json = ConvertTo-Json -InputObject $Value -Compress -Depth 3
    $ascii = [regex]::Replace($json, '[^\x20-\x7e]', { param($match) '\u{0:x4}' -f [int][char]$match.Value })
    [Console]::Out.WriteLine($ascii)
}

function ConvertTo-UtcText($Time) {
    ([datetime]$Time).ToUniversalTime().ToString('yyyy-MM-ddTHH:mm:ssZ')
}

function Find-Child($Parent, [string] $Name) {
    foreach ($child in $Parent.Folders) {
        if ($child.Name -eq $Name) { return $child }
    }
}

function Find-Folder($Session, [string] $Path) {
    # OlDefaultFolders numbers; these work whatever language Outlook is in
    $standard = @{ inbox = 6; sentitems = 5; drafts = 16; deleteditems = 3; junkemail = 23 }
    $parts = @($Path -split '[\\/]' | Where-Object { $_ })
    $key = ($parts[0] -replace '[^A-Za-z]', '').ToLowerInvariant()

    if ($standard.ContainsKey($key)) {
        $folder = $Session.GetDefaultFolder($standard[$key])
    } else {
        $folder = Find-Child $Session $parts[0]
        if ($null -eq $folder) { $folder = Find-Child $Session.DefaultStore.GetRootFolder() $parts[0] }
    }
    foreach ($name in ($parts | Select-Object -Skip 1)) {
        if ($null -ne $folder) { $folder = Find-Child $folder $name }
    }
    if ($null -eq $folder) { throw "There is no Outlook folder '$Path'." }
    $folder
}

function Get-SenderAddress($Item) {
    # Exchange gives an internal address, so look up the real one
    try {
        if ($Item.SenderEmailType -eq 'EX') { return [string]$Item.Sender.GetExchangeUser().PrimarySmtpAddress }
    } catch { }
    [string]$Item.SenderEmailAddress
}

function Write-Listing($Session) {
    $cutoff = (Get-Date).AddDays(-$SinceDays)
    foreach ($path in $folderPaths) {
        try {
            $folder = Find-Folder $Session $path
            $store = [string]$folder.StoreID
            $table = $folder.GetTable()
            $null = $table.Columns.RemoveAll()
            foreach ($column in 'EntryID', 'ReceivedTime', 'LastModificationTime', 'MessageClass') {
                $null = $table.Columns.Add($column)
            }
            while (-not $table.EndOfTable) {
                $row = $table.GetNextRow()
                if ([string]$row.Item('MessageClass') -notlike 'IPM.Note*') { continue }
                $modified = $row.Item('LastModificationTime')
                $received = $row.Item('ReceivedTime')
                if ($null -eq $received) { $received = $modified }
                if ([datetime]$received -lt $cutoff) { continue }
                Write-JsonLine @{
                    kind = 'entry'; folder = $path; store = $store
                    id = [string]$row.Item('EntryID'); modified = ConvertTo-UtcText $modified
                }
            }
        } catch {
            Write-JsonLine @{ kind = 'folder-error'; folder = $path; message = [string]$_.Exception.Message }
        }
    }
}

function Write-Messages($Session) {
    foreach ($line in ([Console]::In.ReadToEnd() -split '\r?\n' | Where-Object { $_ })) {
        $id, $store = $line -split '\|', 2
        try {
            $item = $Session.GetItemFromID($id, $store)
            $attachments = @(foreach ($attachment in $item.Attachments) { try { [string]$attachment.FileName } catch { } })
            $body = [string]$item.Body
            if ($body.Length -gt $MaxBodyLength) { $body = $body.Substring(0, $MaxBodyLength) }
            Write-JsonLine @{
                kind = 'message'; id = $id
                subject = [string]$item.Subject
                sender = [string]$item.SenderName
                senderAddress = Get-SenderAddress $item
                recipients = [string]$item.To
                received = ConvertTo-UtcText $item.ReceivedTime
                attachments = $attachments
                body = $body
            }
        } catch {
            Write-JsonLine @{ kind = 'message-error'; id = $id; message = [string]$_.Exception.Message }
        }
    }
}

function Write-Check($App, $Session) {
    [Console]::Out.WriteLine("OK      Connected to Outlook $($App.Version)")
    foreach ($path in $folderPaths) {
        try {
            $folder = Find-Folder $Session $path
            $count = $folder.Items.Count
            # Reading a body is what Outlook's security warning guards, so try one
            if ($count -gt 0) { $null = [string]$folder.Items.GetFirst().Body }
            [Console]::Out.WriteLine("OK      $path -> $($folder.FolderPath): $count items, contents readable")
        } catch {
            $script:failed = $true
            [Console]::Out.WriteLine("FAILED  $path -> $($_.Exception.Message)")
        }
    }
}

$folderPaths = @($Folders -split ';' | ForEach-Object { $_.Trim() } | Where-Object { $_ })
$wasRunning = [bool](Get-Process outlook -ErrorAction SilentlyContinue)
$failed = $false
$app = $null
try {
    if ($Outlook) {
        $app = $Outlook
    } else {
        if (-not (Test-Path 'Registry::HKEY_CLASSES_ROOT\Outlook.Application')) {
            throw 'Classic Outlook is not installed on this computer.'
        }
        $app = New-Object -ComObject Outlook.Application
    }
    $session = $app.GetNamespace('MAPI')
    switch ($Mode) {
        'check' { Write-Check $app $session }
        'list' { Write-Listing $session }
        'fetch' { Write-Messages $session }
    }
    # Without this line the reader knows the output was cut short
    if ($Mode -ne 'check') { Write-JsonLine @{ kind = 'done' } }
} catch {
    $failed = $true
    if ($Mode -eq 'check') {
        [Console]::Out.WriteLine("FAILED  $($_.Exception.Message)")
    } else {
        Write-JsonLine @{ kind = 'error'; message = [string]$_.Exception.Message }
    }
} finally {
    # Close Outlook only if this script started it and nobody has opened a window since
    if ($app -and -not $Outlook -and -not $wasRunning) {
        try { if ($null -eq $app.ActiveExplorer()) { $app.Quit() } } catch { }
    }
}
if ($failed) { exit 1 }
