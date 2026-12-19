param([Parameter(Mandatory)][string]$Out)
$ErrorActionPreference='Stop'
# Projection onto the fixture frequency in 100 ms windows of 8 kHz mono.
if(!('ToneProbe' -as [type])){
Add-Type -TypeDefinition @"
using System;
public static class ToneProbe {
    public static double Peak(byte[] pcm,int offset) {
        double x=0,y=0;
        for(int i=0;i<800;i++){
            double s=BitConverter.ToInt16(pcm,offset+2*i)/32768.0;
            double phi=2*Math.PI*520*i/8000;
            x+=s*Math.Cos(phi);
            y+=s*Math.Sin(phi);
        }
        return 20*Math.Log10(Math.Max(1e-6, Math.Sqrt(x*x+y*y)/400));
    }
    public static int Motion(byte[] v,int offset){
        int count=0;
        for(int i=offset;i<offset+2304;i++)
            if(Math.Abs(v[i]-v[i-2304])>8)count++;
        return count;
    }
}
"@
}
$rows=foreach($b in 'baseline','candidate'){
    $path="$Out/$b"
    ffmpeg -v error -nostdin -y -i "$path.webm" -map 0:a -ar 8000 -ac 1 -f s16le "$path.pcm" -map 0:v -vf 'fps=10,scale=64:36' -pix_fmt gray -f rawvideo "$path.gray"
    if($LASTEXITCODE){throw "Cannot decode $b"}
    $audio=[IO.File]::ReadAllBytes("$path.pcm")
    $video=[IO.File]::ReadAllBytes("$path.gray")
    $samples=for($i=1;$i -lt [Math]::Min($audio.Length/1600,$video.Length/2304)-1;$i++){
        [pscustomobject]@{Seconds=$i/10;ToneDb=[math]::Round([ToneProbe]::Peak($audio,$i*1600),1);ChangedPixels=[ToneProbe]::Motion($video,$i*2304)}
    }
    $samples | Export-Csv "$path-signal.csv" -NoTypeInformation
    foreach($phase in 'before','gap','after'){
        $slice=switch($phase){
            before {$samples | Where-Object {$_.Seconds -ge 6 -and $_.Seconds -lt 12}}
            gap {$samples | Where-Object {$_.Seconds -ge 20 -and $_.Seconds -lt 23}}
            after {$samples | Where-Object {$_.Seconds -ge 30 -and $_.Seconds -lt 33}}
        }
        $tone=@($slice | Where-Object ToneDb -gt -80).Count
        $motion=@($slice | Where-Object ChangedPixels -gt 20).Count
        $ok=if($phase -eq 'gap'){$tone -eq 0 -and $motion -eq 0}else{[Math]::Min($tone,$motion) -ge $slice.Count*0.8}
        [pscustomobject]@{Build=$b;Phase=$phase;Windows=$slice.Count;Tone=$tone;Motion=$motion;PeakDb=($slice|Measure-Object ToneDb -Maximum).Maximum;Pass=($ok -and $slice.Count -ge 30)}
    }
}
$rows | Export-Csv "$Out/signals.csv" -NoTypeInformation
$rows | Format-Table
if($rows | Where-Object {!$_.Pass}){throw 'Recorded output check failed'}

