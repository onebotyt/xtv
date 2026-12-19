param(
    [int]$Port = 8765,
    [string]$ReportPath = (Join-Path $PSScriptRoot "latest-report.json"),
    [string]$CommandFile = (Join-Path $PSScriptRoot "pending-command.json")
)

$ErrorActionPreference = "Stop"

# Initialize empty command file if missing
if (-not (Test-Path $CommandFile)) {
    '{"id":"","type":"","value":""}' | Set-Content -Path $CommandFile -Encoding UTF8
}

$lanIp = (Get-NetIPAddress -AddressFamily IPv4 | Where-Object { $_.IPAddress -like '192.168.*' -or $_.IPAddress -like '10.*' } | Select-Object -First 1 -ExpandProperty IPAddress)
$listener = [System.Net.Sockets.TcpListener]::new([System.Net.IPAddress]::Any, $Port)
$listener.Start()

Write-Host "========================================" -ForegroundColor Cyan
Write-Host "  TV Base Bridge Server Running" -ForegroundColor Cyan
Write-Host "  Local URL : http://$($lanIp):$Port" -ForegroundColor Green
Write-Host "  Report log: $ReportPath" -ForegroundColor Gray
Write-Host "  Cmd file  : $CommandFile" -ForegroundColor Gray
Write-Host "  Press Ctrl+C to stop" -ForegroundColor Gray
Write-Host "========================================" -ForegroundColor Cyan

function Send-HttpResponse {
    param(
        [System.Net.Sockets.NetworkStream]$Stream,
        [int]$StatusCode,
        [string]$StatusText,
        [string]$Body
    )
    $bodyBytes = [System.Text.Encoding]::UTF8.GetBytes($Body)
    $header = "HTTP/1.1 $StatusCode $StatusText`r`nContent-Type: application/json; charset=utf-8`r`nContent-Length: $($bodyBytes.Length)`r`nConnection: close`r`n`r`n"
    $headerBytes = [System.Text.Encoding]::ASCII.GetBytes($header)
    $Stream.Write($headerBytes, 0, $headerBytes.Length)
    $Stream.Write($bodyBytes, 0, $bodyBytes.Length)
    $Stream.Flush()
}

try {
    while ($true) {
        $client = $listener.AcceptTcpClient()
        try {
            $client.ReceiveTimeout = 5000
            $stream = $client.GetStream()
            $ms = New-Object System.IO.MemoryStream
            $buf = New-Object byte[] 4096

            # Read headers first
            $headerEnd = -1
            $rawStr = ""
            while ($headerEnd -lt 0) {
                $read = $stream.Read($buf, 0, $buf.Length)
                if ($read -le 0) { break }
                $ms.Write($buf, 0, $read)
                $rawStr = [System.Text.Encoding]::UTF8.GetString($ms.ToArray())
                $headerEnd = $rawStr.IndexOf("`r`n`r`n")
            }

            if ($headerEnd -lt 0) {
                Send-HttpResponse -Stream $stream -StatusCode 400 -StatusText "Bad Request" -Body '{"error":"invalid request"}'
                continue
            }

            $headerPart = $rawStr.Substring(0, $headerEnd)
            $firstLine = ($headerPart -split "`r`n")[0]
            $parts = $firstLine -split " "
            $method = $parts[0]
            $path = ($parts[1] -split "\?")[0]

            # Content-Length
            $contentLength = 0
            foreach ($line in ($headerPart -split "`r`n")) {
                if ($line -match "^Content-Length:\s*(\d+)") {
                    $contentLength = [int]$matches[1]
                }
            }

            $bodyBytesStart = $headerEnd + 4
            $allBytes = $ms.ToArray()
            $bodyMs = New-Object System.IO.MemoryStream
            if ($allBytes.Length -gt $bodyBytesStart) {
                $bodyMs.Write($allBytes, $bodyBytesStart, $allBytes.Length - $bodyBytesStart)
            }
            while ($bodyMs.Length -lt $contentLength) {
                $read = $stream.Read($buf, 0, $buf.Length)
                if ($read -le 0) { break }
                $bodyMs.Write($buf, 0, $read)
            }
            $bodyText = [System.Text.Encoding]::UTF8.GetString($bodyMs.ToArray())

            $ts = Get-Date -Format "HH:mm:ss"
            switch ("$method $path") {
                "GET /ping" {
                    Write-Host "[$ts] PING from $($client.Client.RemoteEndPoint)" -ForegroundColor Green
                    $reply = @{ ok = $true; server = "pc-bridge"; time = $ts } | ConvertTo-Json -Compress
                    Send-HttpResponse -Stream $stream -StatusCode 200 -StatusText "OK" -Body $reply
                }
                "POST /report" {
                    $bodyText | Set-Content -Path $ReportPath -Encoding UTF8
                    $obj = $bodyText | ConvertFrom-Json
                    Write-Host "[$ts] REPORT from $($obj.manufacturer) $($obj.model) | Android $($obj.android_release) (SDK $($obj.sdk_int)) | $($obj.app_count) apps | adb=$($obj.adb_enabled)" -ForegroundColor Cyan
                    $reply = @{ ok = $true; saved = $ReportPath } | ConvertTo-Json -Compress
                    Send-HttpResponse -Stream $stream -StatusCode 200 -StatusText "OK" -Body $reply
                }
                "GET /command" {
                    $cmdJson = Get-Content -Path $CommandFile -Raw
                    Send-HttpResponse -Stream $stream -StatusCode 200 -StatusText "OK" -Body $cmdJson
                }
                default {
                    Send-HttpResponse -Stream $stream -StatusCode 404 -StatusText "Not Found" -Body '{"error":"not found"}'
                }
            }
        } catch {
            Write-Host "Error handling client: $($_.Exception.Message)" -ForegroundColor Yellow
        } finally {
            $client.Close()
        }
    }
} finally {
    $listener.Stop()
}
