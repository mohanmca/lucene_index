# Runs the real outlook-classic.ps1 against a made-up mailbox described by mailbox.json, both next to this file.
param([string] $Mode, [string] $Folders, [int] $SinceDays = 365)
$ErrorActionPreference = 'Stop'
$mailbox = Get-Content -Raw -Encoding UTF8 "$PSScriptRoot\mailbox.json" | ConvertFrom-Json

# Outlook gives local times that don't say they are local
function ConvertTo-OutlookTime($Text) {
    [datetime]::SpecifyKind([DateTimeOffset]::Parse($Text).LocalDateTime, 'Unspecified')
}

function New-Folder([string] $Name, $Messages, $Children = @()) {
    $folder = [pscustomobject]@{ Name = $Name; StoreID = 'STORE'; Folders = $Children; Messages = @($Messages | Where-Object { $_ }) }
    $folder | Add-Member ScriptMethod GetTable {
        $columns = [pscustomobject]@{}
        $columns | Add-Member ScriptMethod RemoveAll { }
        $columns | Add-Member ScriptMethod Add { param($Name) $Name }
        $table = [pscustomobject]@{ Columns = $columns; Rows = $this.Messages; Position = 0 }
        $table | Add-Member ScriptProperty EndOfTable { $this.Position -ge $this.Rows.Count }
        $table | Add-Member ScriptMethod GetNextRow {
            $message = $this.Rows[$this.Position]
            $this.Position++
            $row = [pscustomobject]@{ Values = @{
                EntryID = $message.id
                ReceivedTime = ConvertTo-OutlookTime $message.received
                LastModificationTime = ConvertTo-OutlookTime $message.modified
                MessageClass = $message.class
            } }
            $row | Add-Member ScriptMethod Item { param($Name) $this.Values[$Name] }
            $row
        }
        $table
    }
    $folder
}

$projects = New-Folder 'Projects' $mailbox.projects
$mockFolders = @{
    6 = New-Folder 'Posteingang' $mailbox.inbox @($projects)   # A German Outlook
    5 = New-Folder 'Gesendete Elemente' $mailbox.sent
}
$mockRoot = [pscustomobject]@{ Folders = @($mockFolders[6], $mockFolders[5]) }
$store = [pscustomobject]@{}
$store | Add-Member ScriptMethod GetRootFolder { $mockRoot }
$mockSession = [pscustomobject]@{ Folders = @(); DefaultStore = $store }
$mockSession | Add-Member ScriptMethod GetDefaultFolder {
    param($Number)
    if ($Number -eq 6 -and $mailbox.inboxFails) { throw 'The inbox is not available.' }
    $mockFolders[$Number]
}
$mockSession | Add-Member ScriptMethod GetItemFromID {
    param($Id, $StoreId)
    if ($StoreId -ne 'STORE') { throw "Wrong store '$StoreId'" }
    $message = @($mailbox.inbox) + @($mailbox.sent) + @($mailbox.projects) | Where-Object { $_.id -eq $Id }
    if (-not $message) { throw 'The message is gone.' }
    [pscustomobject]@{
        Subject = $message.subject; SenderName = $message.sender; SenderEmailType = 'SMTP'
        SenderEmailAddress = $message.address; To = $message.to; Body = $message.body
        ReceivedTime = ConvertTo-OutlookTime $message.received
        Attachments = @($message.attachments | Where-Object { $_ } | ForEach-Object { [pscustomobject]@{ FileName = $_ } })
    }
}
$outlook = [pscustomobject]@{ Version = 'mock' }
$outlook | Add-Member ScriptMethod GetNamespace {
    if ($mailbox.outlookFails) { throw 'Outlook is not available.' }
    $mockSession
}

$arguments = @{ Mode = $Mode; Outlook = $outlook; SinceDays = $SinceDays }
if ($Folders) { $arguments.Folders = $Folders }
& "$PSScriptRoot\outlook-classic.ps1" @arguments
