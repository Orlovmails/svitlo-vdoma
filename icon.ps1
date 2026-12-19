param($out)
Add-Type -AssemblyName System.Drawing
$b = New-Object Drawing.Bitmap 144,144; $g = [Drawing.Graphics]::FromImage($b); $g.SmoothingMode = 'AntiAlias'
$p = New-Object Drawing.Drawing2D.GraphicsPath
foreach ($a in @(@(6,6,180),@(98,6,270),@(98,98,0),@(6,98,90))) { $p.AddArc($a[0],$a[1],40,40,$a[2],90) }
$p.CloseFigure(); $g.FillPath((New-Object Drawing.SolidBrush ([Drawing.Color]::FromArgb(255,249,168,37))), $p)
$w = [Drawing.Brushes]::White
$g.FillEllipse($w, 42, 24, 60, 60); $g.FillRectangle($w, 56, 74, 32, 22); $g.FillRectangle($w, 56, 101, 32, 7); $g.FillRectangle($w, 62, 113, 20, 7)
$g.Dispose(); $b.Save($out, [Drawing.Imaging.ImageFormat]::Png)
