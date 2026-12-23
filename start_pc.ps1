$ErrorActionPreference = "Stop"
Set-Location $PSScriptRoot

$llamaServer = (Get-Command llama-server -ErrorAction SilentlyContinue).Source
if (-not $llamaServer) {
  $wingetPath = Join-Path $env:LOCALAPPDATA "Microsoft\WinGet\Packages\ggml.llamacpp_Microsoft.Winget.Source_8wekyb3d8bbwe\llama-server.exe"
  if (Test-Path $wingetPath) {
    $llamaServer = $wingetPath
  } else {
    Write-Error "llama-server.exe not found in PATH or WinGet packages."
  }
}

Write-Host "Starting Crop Disease AI local server on http://127.0.0.1:5001 ..."
& $llamaServer `
  --model ".\models\vlm\SmolVLM-500M-Instruct-Q8_0.gguf" `
  --mmproj ".\models\projector\mmproj-SmolVLM-500M-Instruct-Q8_0.gguf" `
  --no-mmproj-offload `
  --host 127.0.0.1 `
  --port 5001 `
  --path ".\web"
