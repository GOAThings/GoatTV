# logo.ps1 PASTA : o logótipo para a janela do instalador (ver goattv.iss), a cores e apagado, para o Windows escuro e o claro, em cada tamanho de letra
# do Windows (100 % a 300 %): dark-150.bmp, dark-off-150.bmp… Sai já sobre a cor da página, que o instalador não sabe de transparências.
param([Parameter(Mandatory)][string]$Out)
Add-Type -AssemblyName System.Drawing
$assets = Join-Path $PSScriptRoot "..\..\tvos"
$looks = @(
    @{ name = "dark"; page = "#0A0B0E"; light = 0.62; show = 0.40; from = "$assets\GoatTV\Assets.xcassets\opening_logo.imageset\opening_logo.png" },
    @{ name = "light"; page = "#F1F3F8"; light = 1.0; show = 0.17; from = "$assets\Wide\Look\Look.xcassets\opening_logo_light.imageset\opening_logo_light.png" })
New-Item -ItemType Directory -Force $Out | Out-Null
foreach ($look in $looks) {
    $logo = [System.Drawing.Image]::FromFile((Resolve-Path $look.from).Path)
    $g = $look.light
    $grey = New-Object System.Drawing.Imaging.ColorMatrix(, [single[][]]@(
        [single[]]@((0.299 * $g), (0.299 * $g), (0.299 * $g), 0, 0), [single[]]@((0.587 * $g), (0.587 * $g), (0.587 * $g), 0, 0), [single[]]@((0.114 * $g), (0.114 * $g), (0.114 * $g), 0, 0),
        [single[]]@(0, 0, 0, $look.show, 0), [single[]]@(0, 0, 0, 0, 1)))
    foreach ($scale in 100, 125, 150, 175, 200, 250, 300) {
        $w = [int](250 * $scale / 100); $h = [int]($w * $logo.Height / $logo.Width)
        # Aos poucos, a metade de cada vez: de uma só vez as letras pequenas ficavam às escadinhas.
        $small = New-Object System.Drawing.Bitmap $logo
        while ($small.Width -gt $w) {
            $nw = [Math]::Max($w, [int]($small.Width / 2)); $next = New-Object System.Drawing.Bitmap $nw, ([Math]::Max($h, [int]($small.Height * $nw / $small.Width)))
            $c = [System.Drawing.Graphics]::FromImage($next); $c.InterpolationMode = "HighQualityBicubic"; $c.PixelOffsetMode = "HighQuality"
            $c.DrawImage($small, 0, 0, $next.Width, $next.Height); $c.Dispose(); $small.Dispose(); $small = $next
        }
        foreach ($off in $false, $true) {
            $page = New-Object System.Drawing.Bitmap $w, $h, ([System.Drawing.Imaging.PixelFormat]::Format24bppRgb)
            $c = [System.Drawing.Graphics]::FromImage($page); $c.Clear([System.Drawing.ColorTranslator]::FromHtml($look.page))
            $c.InterpolationMode = "HighQualityBicubic"; $c.PixelOffsetMode = "HighQuality"
            $how = New-Object System.Drawing.Imaging.ImageAttributes; if ($off) { $how.SetColorMatrix($grey) }
            $c.DrawImage($small, (New-Object System.Drawing.Rectangle 0, 0, $w, $h), 0, 0, $small.Width, $small.Height, "Pixel", $how); $c.Dispose()
            $page.Save("$Out\$($look.name)$(if ($off) { '-off' })-$scale.bmp", [System.Drawing.Imaging.ImageFormat]::Bmp); $page.Dispose()
        }
        $small.Dispose()
    }
    $logo.Dispose()
}
