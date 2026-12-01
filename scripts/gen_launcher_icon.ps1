Add-Type -AssemblyName System.Drawing

$src = "C:\Users\MINISFORUM\Desktop\校徽.jpg"
$res = "C:\Users\MINISFORUM\Desktop\youwu-main\app\src\main\res"
$img = [System.Drawing.Bitmap]::FromFile($src)

# 1) 找到徽标非白区域的包围盒
$minX = $img.Width; $minY = $img.Height; $maxX = -1; $maxY = -1
$step = 2
for ($y = 0; $y -lt $img.Height; $y += $step) {
    for ($x = 0; $x -lt $img.Width; $x += $step) {
        $c = $img.GetPixel($x, $y)
        if ($c.R -lt 245 -or $c.G -lt 245 -or $c.B -lt 245) {
            if ($x -lt $minX) { $minX = $x }
            if ($x -gt $maxX) { $maxX = $x }
            if ($y -lt $minY) { $minY = $y }
            if ($y -gt $maxY) { $maxY = $y }
        }
    }
}
"bbox: $minX,$minY -> $maxX,$maxY"

$bw = $maxX - $minX + 1
$bh = $maxY - $minY + 1
$side = [Math]::Max($bw, $bh)
$cx = $minX + $bw / 2.0
$cy = $minY + $bh / 2.0
$cropX = [int]($cx - $side / 2.0)
$cropY = [int]($cy - $side / 2.0)

# 2) 裁成正方形并做圆形蒙版（徽标本身是圆形，方形留白要去掉）
$badge = New-Object System.Drawing.Bitmap($side, $side, [System.Drawing.Imaging.PixelFormat]::Format32bppArgb)
$g = [System.Drawing.Graphics]::FromImage($badge)
$g.SmoothingMode = [System.Drawing.Drawing2D.SmoothingMode]::AntiAlias
$g.InterpolationMode = [System.Drawing.Drawing2D.InterpolationMode]::HighQualityBicubic
$g.PixelOffsetMode = [System.Drawing.Drawing2D.PixelOffsetMode]::HighQuality
$g.Clear([System.Drawing.Color]::Transparent)
$path = New-Object System.Drawing.Drawing2D.GraphicsPath
$path.AddEllipse(1.5, 1.5, $side - 3, $side - 3)
$g.SetClip($path)
$destRect = New-Object System.Drawing.Rectangle(0, 0, $side, $side)
$srcRect = New-Object System.Drawing.Rectangle($cropX, $cropY, $side, $side)
$g.DrawImage($img, $destRect, $srcRect, [System.Drawing.GraphicsUnit]::Pixel)
$g.Dispose()

function Save-Scaled {
    param($canvasW, $canvasH, $badgeScale, $bgColor, $round, $outPath)
    $bmp = New-Object System.Drawing.Bitmap($canvasW, $canvasH, [System.Drawing.Imaging.PixelFormat]::Format32bppArgb)
    $gg = [System.Drawing.Graphics]::FromImage($bmp)
    $gg.SmoothingMode = [System.Drawing.Drawing2D.SmoothingMode]::AntiAlias
    $gg.InterpolationMode = [System.Drawing.Drawing2D.InterpolationMode]::HighQualityBicubic
    $gg.PixelOffsetMode = [System.Drawing.Drawing2D.PixelOffsetMode]::HighQuality
    $gg.Clear([System.Drawing.Color]::Transparent)
    if ($bgColor) {
        $brush = New-Object System.Drawing.SolidBrush($bgColor)
        if ($round) { $gg.FillEllipse($brush, 0, 0, $canvasW - 1, $canvasH - 1) }
        else { $gg.FillRectangle($brush, 0, 0, $canvasW, $canvasH) }
        $brush.Dispose()
    }
    $d = [int]($canvasW * $badgeScale)
    $ox = [int](($canvasW - $d) / 2)
    $oy = [int](($canvasH - $d) / 2)
    $gg.DrawImage($badge, $ox, $oy, $d, $d)
    $gg.Dispose()
    $dir = Split-Path $outPath
    if (-not (Test-Path -LiteralPath $dir)) { New-Item -ItemType Directory -Force -Path $dir | Out-Null }
    $bmp.Save($outPath, [System.Drawing.Imaging.ImageFormat]::Png)
    $bmp.Dispose()
    "saved $outPath"
}

$white = [System.Drawing.Color]::White

# 自适应图标前景（108dp 画布，徽标占约 69%，落在系统安全区里）
Save-Scaled 432 432 0.69 $null $false "$res\drawable-nodpi\ic_launcher_foreground.png"
# 应用内 logo（欢迎页）
Save-Scaled 256 256 0.98 $null $false "$res\drawable-nodpi\ic_app_logo.png"
# Google Play 512 图
Save-Scaled 512 512 0.78 $white $false "$res\drawable-nodpi\ic_launcher_playstore.png"

# 传统启动图标（Android 7.x 及部分桌面直接使用）
$sizes = @{ "mdpi" = 48; "hdpi" = 72; "xhdpi" = 96; "xxhdpi" = 144; "xxxhdpi" = 192 }
foreach ($k in $sizes.Keys) {
    $s = $sizes[$k]
    Save-Scaled $s $s 0.78 $white $false "$res\mipmap-$k\ic_launcher.png"
    Save-Scaled $s $s 0.88 $white $true  "$res\mipmap-$k\ic_launcher_round.png"
}

$img.Dispose()
$badge.Dispose()
"done"
