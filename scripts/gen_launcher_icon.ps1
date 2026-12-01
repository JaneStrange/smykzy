# 生成启动图标与商店图：统一使用与「关于」页一致的浅灰蓝底板（BrandGreenSoft #E8EDF4）
# 徽标源：app/src/main/res/drawable-nodpi/ic_app_logo.png（透明底校徽）
Add-Type -AssemblyName System.Drawing

$res = Join-Path (Split-Path $PSScriptRoot -Parent) "app\src\main\res"
$srcLogo = Join-Path $res "drawable-nodpi\ic_app_logo.png"
$bgColor = [System.Drawing.Color]::FromArgb(255, 0xE8, 0xED, 0xF4)
$white = [System.Drawing.Color]::White

$img = [System.Drawing.Bitmap]::FromFile($srcLogo)

# 1) 取徽标非透明包围盒
$minX = $img.Width; $minY = $img.Height; $maxX = -1; $maxY = -1
for ($y = 0; $y -lt $img.Height; $y++) {
    for ($x = 0; $x -lt $img.Width; $x++) {
        if ($img.GetPixel($x, $y).A -gt 12) {
            if ($x -lt $minX) { $minX = $x }
            if ($x -gt $maxX) { $maxX = $x }
            if ($y -lt $minY) { $minY = $y }
            if ($y -gt $maxY) { $maxY = $y }
        }
    }
}
$bw = $maxX - $minX + 1
$bh = $maxY - $minY + 1
$side = [Math]::Max($bw, $bh)
$cx = $minX + $bw / 2.0
$cy = $minY + $bh / 2.0
$cropX = [int]($cx - $side / 2.0)
$cropY = [int]($cy - $side / 2.0)

$badge = New-Object System.Drawing.Bitmap($side, $side, [System.Drawing.Imaging.PixelFormat]::Format32bppArgb)
$bg = [System.Drawing.Graphics]::FromImage($badge)
$bg.SmoothingMode = [System.Drawing.Drawing2D.SmoothingMode]::AntiAlias
$bg.InterpolationMode = [System.Drawing.Drawing2D.InterpolationMode]::HighQualityBicubic
$bg.PixelOffsetMode = [System.Drawing.Drawing2D.PixelOffsetMode]::HighQuality
$bg.Clear([System.Drawing.Color]::Transparent)
$srcRect = New-Object System.Drawing.Rectangle($cropX, $cropY, $side, $side)
$dstRect = New-Object System.Drawing.Rectangle(0, 0, $side, $side)
$bg.DrawImage($img, $dstRect, $srcRect, [System.Drawing.GraphicsUnit]::Pixel)
$bg.Dispose()

function Save-Icon {
    param([int]$size, [double]$scale, [string]$shape, [System.Drawing.Color]$fill, [string]$outPath)
    $bmp = New-Object System.Drawing.Bitmap($size, $size, [System.Drawing.Imaging.PixelFormat]::Format32bppArgb)
    $g = [System.Drawing.Graphics]::FromImage($bmp)
    $g.SmoothingMode = [System.Drawing.Drawing2D.SmoothingMode]::AntiAlias
    $g.InterpolationMode = [System.Drawing.Drawing2D.InterpolationMode]::HighQualityBicubic
    $g.PixelOffsetMode = [System.Drawing.Drawing2D.PixelOffsetMode]::HighQuality
    $g.Clear([System.Drawing.Color]::Transparent)
    $brush = New-Object System.Drawing.SolidBrush($fill)
    if ($shape -eq "circle") { $g.FillEllipse($brush, 0, 0, $size - 1, $size - 1) }
    else { $g.FillRectangle($brush, 0, 0, $size, $size) }
    $brush.Dispose()
    $d = [int]($size * $scale)
    $ox = [int](($size - $d) / 2)
    $oy = [int](($size - $d) / 2)
    $g.DrawImage($badge, $ox, $oy, $d, $d)
    $g.Dispose()
    $dir = Split-Path $outPath -Parent
    if (-not (Test-Path -LiteralPath $dir)) { New-Item -ItemType Directory -Force -Path $dir | Out-Null }
    $bmp.Save($outPath, [System.Drawing.Imaging.ImageFormat]::Png)
    $bmp.Dispose()
    "saved $outPath"
}

# 传统启动图标（方形 / 圆形），底板与关于页一致
$sizes = [ordered]@{ "mdpi" = 48; "hdpi" = 72; "xhdpi" = 96; "xxhdpi" = 144; "xxxhdpi" = 192 }
foreach ($k in $sizes.Keys) {
    $s = $sizes[$k]
    Save-Icon $s 0.66 "square" $bgColor (Join-Path $res "mipmap-$k\ic_launcher.png")
    Save-Icon $s 0.62 "circle" $bgColor (Join-Path $res "mipmap-$k\ic_launcher_round.png")
}

# 商店图与启动器预览图
Save-Icon 512 0.66 "square" $bgColor (Join-Path $res "drawable-nodpi\ic_launcher_playstore.png")
Save-Icon 432 0.66 "square" $bgColor (Join-Path $res "drawable-nodpi\ic_launcher_preview.png")

$img.Dispose()
$badge.Dispose()
"done"
