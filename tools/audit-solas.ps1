param(
    [Parameter(Mandatory=$true)][string]$SourceDirectory,
    [string]$OutputFile
)
$ErrorActionPreference = 'Stop'
if (!$OutputFile) { $OutputFile = Join-Path $PSScriptRoot '../docs/solas-source-inventory.json' }
$shaderRoot = (Resolve-Path (Join-Path $SourceDirectory 'shaders')).Path
$programs = @()
$uniforms = @{}
foreach ($file in Get-ChildItem -LiteralPath $shaderRoot -Recurse -File | Where-Object Extension -in '.glsl','.csh','.fsh','.vsh') {
    $content = [IO.File]::ReadAllText($file.FullName)
    $relative = $file.FullName.Substring($shaderRoot.Length + 1).Replace('\','/')
    $bindings = @()
    foreach ($declaration in [regex]::Matches($content, '(?m)^\s*(?:writeonly\s+|readonly\s+)?uniform\s+(\w+)\s+([^;{}]+);')) {
        $type = $declaration.Groups[1].Value
        foreach ($variable in $declaration.Groups[2].Value.Split(',')) {
            $name = [regex]::Match($variable.Trim(), '^\w+').Value
            if (!$name) { continue }
            $bindings += @{ name=$name; type=$type }
            if (!$uniforms.ContainsKey($name)) { $uniforms[$name]=@{ name=$name; type=$type; files=@() } }
            $uniforms[$name].files += $relative
        }
    }
    if ($relative.StartsWith('programs/')) {
        $outputs = @([regex]::Matches($content,'DRAWBUFFERS:\s*([0-9]+)') | ForEach-Object { $_.Groups[1].Value } | Sort-Object -Unique)
        $programs += @{ file=$relative; uniforms=$bindings; outputs=$outputs; compute=($content -match 'gl_GlobalInvocationID|local_size_'); storageWrites=($content -match 'imageStore\(') }
    }
}
$properties = [IO.File]::ReadAllText((Join-Path $shaderRoot 'shaders.properties'))
$final = [IO.File]::ReadAllText((Join-Path $shaderRoot 'programs/final.glsl'))
$formats = @([regex]::Matches($final,'const int (colortex\d+)Format\s*=\s*(\w+)') | ForEach-Object { @{ target=$_.Groups[1].Value; format=$_.Groups[2].Value } })
$inventory = [ordered]@{
    sourceName = (Split-Path $SourceDirectory -Leaf)
    note = 'Static inventory includes conditional features and integrations, not just a single enabled profile.'
    dimensions = @('overworld','nether','end')
    programs = $programs
    uniforms = @($uniforms.Values | Sort-Object { $_.name })
    targetFormats = $formats
    imageDeclarations = @([regex]::Matches($properties,'(?m)^image\.[^\r\n]+') | ForEach-Object Value)
    profiles = @([regex]::Matches($properties,'(?m)^profile\.[^\r\n]+') | ForEach-Object Value)
    textures = @(Get-ChildItem (Join-Path $shaderRoot 'tex') -File | Where-Object Extension -eq '.png' | ForEach-Object { @{ name=$_.Name; bytes=$_.Length } })
    materialFiles = @('block.properties','entity.properties','item.properties')
}
$json = $inventory | ConvertTo-Json -Depth 12
[IO.File]::WriteAllText([IO.Path]::GetFullPath($OutputFile), $json, [Text.UTF8Encoding]::new($false))
Write-Output "Inventoried $($programs.Count) programs and $($uniforms.Count) uniform names."
