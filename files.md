Set-Service -Name 'CodexSandboxService.OpenAI.Codex' -StartupType Manual
Stop-Service -Name 'CodexSandboxService.OpenAI.Codex'
Get-Service | Format-Table Name, DisplayName, Status, StartType -AutoSize
Stop-Process -Name claude -Force