#Requires -Version 7
# Встановлює APK на телефон через Wi-Fi: SSH від Homedroid, root через Magisk.
#   .\deploy.ps1 .\PowerWatch.apk -Phone 192.168.1.10 -Key $HOME\.ssh\id_ed25519
# Адресу й ключ можна один раз задати у змінних середовища POWERWATCH_PHONE і POWERWATCH_KEY.
param(
    [Parameter(Mandatory)] [string] $Apk,
    [string] $Phone = $env:POWERWATCH_PHONE,
    [int] $Port = 8022,
    [string] $Key = $env:POWERWATCH_KEY
)
$ErrorActionPreference = 'Stop'
if (-not $Phone -or -not $Key) { throw 'Вкажіть -Phone (адреса телефона) і -Key (SSH-ключ)' }
$file = (Resolve-Path -LiteralPath $Apk).Path
if ($file -notlike '*.apk') { throw 'Потрібен файл .apk' }
$opts = '-i', $Key, '-o', 'IdentitiesOnly=yes', '-o', 'BatchMode=yes', '-o', 'ConnectTimeout=10'
$busybox = '/sbin/.magisk/busybox/busybox'
function Invoke-Phone([string] $Command) {
    $out = & ssh @opts -p $Port "phone@$Phone" $Command 2>&1 | ForEach-Object { "$_" } | Where-Object { $_ -notmatch 'linker' }
    $script:Code = $LASTEXITCODE
    return ($out -join "`n").Trim()
}

$id = Invoke-Phone '/sbin/su -c id'
if ($id -notmatch 'uid=0') { throw "Немає зв’язку або root: $id" }

Write-Host "Передаю $([IO.Path]::GetFileName($file))..."
$batch = New-TemporaryFile
try {
    Set-Content -LiteralPath $batch -Encoding ascii -Value "put `"$(($file | Resolve-Path -Relative) -replace '\\', '/')`" deploy.apk"
    & sftp @opts -q -P $Port -b $batch "phone@$Phone" | Out-Null
    if ($LASTEXITCODE) { throw 'Файл не передався' }
} finally { Remove-Item -LiteralPath $batch }

$want = (Get-FileHash -LiteralPath $file -Algorithm SHA256).Hash.ToLower()
$got = Invoke-Phone "/sbin/su -c '$busybox sha256sum /data/data/dev.homedroid/files/home/deploy.apk'"
if (-not $got.Contains($want)) { throw "Файл дійшов із помилкою: $got" }

# Встановлення йде окремо від SSH: якщо оновлюється сам Homedroid, з’єднання обірветься.
$tmp = '/data/local/tmp/deploy'
$job = "mv /data/data/dev.homedroid/files/home/deploy.apk $tmp.apk; chown shell:shell $tmp.apk; chmod 644 $tmp.apk; rm -f $tmp.log; " +
    "$busybox setsid sh -c `"pm install -r $tmp.apk > $tmp.tmp 2>&1; rm $tmp.apk; mv $tmp.tmp $tmp.log`" >/dev/null 2>&1 & sleep 2"
Write-Host 'Встановлюю...'
Invoke-Phone "/sbin/su -c '$job'" | Out-Null

foreach ($i in 1..40) {
    Start-Sleep 3
    try { $log = Invoke-Phone "/sbin/su -c 'cat $tmp.log 2>/dev/null'" } catch { continue }
    if ($Code -eq 0 -and $log -match 'Success|Failure|Error') {
        Invoke-Phone "/sbin/su -c 'rm -f $tmp.log'" | Out-Null
        if ($log -match 'Success') { Write-Host 'Готово: встановлено' -ForegroundColor Green; exit 0 }
        Write-Host "Не встановлено: $log" -ForegroundColor Red; exit 1
    }
}
Write-Host 'Телефон не відповів за 2 хвилини.' -ForegroundColor Red
exit 1
