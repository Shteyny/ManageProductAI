$ErrorActionPreference='Stop'
Set-Location $PSScriptRoot
$root=$PSScriptRoot
$lanHost = $env:JADE_HOST
$addresses = Get-NetIPAddress -AddressFamily IPv4 -AddressState Preferred |
    Where-Object { $_.IPAddress -notmatch '^(127\.|169\.254\.|0\.)' }
if (!$lanHost) {
    $physical = (Get-NetAdapter -Physical | Where-Object Status -eq 'Up').ifIndex
    $private = $addresses | Where-Object { $_.IPAddress -match '^(10\.|192\.168\.|172\.(1[6-9]|2[0-9]|3[01])\.)' }
    $lanHost = ($private | Sort-Object @{Expression={$_.InterfaceIndex -notin $physical}}, InterfaceIndex |
        Select-Object -First 1).IPAddress
}
if (!$lanHost -or $lanHost -notin $addresses.IPAddress) {
    throw 'Set JADE_HOST to an IPv4 address assigned to this LAN interface.'
}
Write-Output "JADE delivery server: ${lanHost}:1100 (rental: ${lanHost}:1101)"
$bin=if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin' } elseif (Test-Path 'F:\android\jbr\bin\javac.exe') { 'F:\android\jbr\bin' } else { Split-Path (Get-Command javac.exe).Source }
if (Get-Command mvn.cmd -ErrorAction SilentlyContinue) {
    & mvn.cmd -q compile dependency:build-classpath '-Dmdep.outputFile=target/runtime-cp.txt'
    if ($LASTEXITCODE) { throw 'Maven build failed' }
    $deps=(Get-Content target/runtime-cp.txt -Raw).Trim()
} else {
# Reuse the dependency paths recorded during the last Maven test run.
$xml=[xml](Get-Content (Get-ChildItem target/surefire-reports/*.xml | Select-Object -First 1) -Raw -Encoding UTF8)
$deps=($xml.testsuite.properties.property.Where({$_.name -eq 'java.class.path'}).value.Split(';') | Where-Object {$_ -like '*.jar'}) -join ';'
}
$run=(New-Item -ItemType Directory -Path "target/jade-$(Get-Date -Format yyyyMMdd-HHmmss)").FullName
Write-Output $run
$classes=(New-Item -ItemType Directory "$run/classes").FullName
$files=(Get-ChildItem src/main/java -Recurse -Filter *.java).FullName
& "$bin/javac.exe" --release 17 -encoding UTF-8 -cp $deps -d $classes $files
if($LASTEXITCODE){throw 'Compilation failed'}
Copy-Item src/main/resources/* $classes -Recurse
function Start-JadeWindow($name,[string]$parameters){
$d=(New-Item -ItemType Directory "$run/$name").FullName
if ($name -eq 'sniffer-delivery') {
    'preload=dispatcher;optimizer-*;order-*;vehicle-*;store-*;time-window-*' | Set-Content "$d/sniffer.properties" -Encoding ascii
}
New-Item -ItemType Junction -Path "$d/data" -Target "$root/data" | Out-Null
$p=Start-Process "$bin/java.exe" -WindowStyle Hidden -WorkingDirectory $d -ArgumentList "--add-exports=java.xml/com.sun.org.apache.xerces.internal.jaxp=ALL-UNNAMED -cp `"$classes;$deps`" $parameters" -RedirectStandardOutput "$run/$name.log" -RedirectStandardError "$run/$name.err" -PassThru
"$name $($p.Id)" | Tee-Object "$run/processes.txt" -Append
}
function Wait-JadePort($port){
for($i=0;$i -lt 100;$i++){
if([Net.NetworkInformation.IPGlobalProperties]::GetIPGlobalProperties().GetActiveTcpListeners().Port -contains $port){return}
Start-Sleep -Milliseconds 300
}
throw "Port $port unavailable"
}
foreach($port in 1100,1101,7780,7781,15004,15005,15006){if([Net.NetworkInformation.IPGlobalProperties]::GetIPGlobalProperties().GetActiveTcpListeners().Port -contains $port){throw "Busy $port"}}
Start-JadeWindow rental "-Djade.platform.id=rental -Djade.rma=true -Djade.mtp.url=http://${lanHost}:7781/acc com.delivery.Main --rental-platform --gui --host=${lanHost} --port=1101"
Start-JadeWindow delivery "-Djade.platform.id=delivery -Djade.rma=true -Djade.mtp.url=http://${lanHost}:7780/acc -Drental.platform.id=rental -Drental.mtp.url=http://${lanHost}:7781/acc com.delivery.Main --gui --start --remote-rental --host=${lanHost} --port=1100"
Wait-JadePort 1100
Wait-JadePort 1101
Wait-JadePort 7781
Wait-JadePort 7780
Start-JadeWindow client "-Djade.local.port=15004 com.delivery.Main --gui --start --role=client --host=${lanHost} --port=1100"
Start-JadeWindow sniffer-delivery "jade.Boot -container -host ${lanHost} -port 1100 -local-host ${lanHost} -local-port 15005 -agents sniffer-delivery:jade.tools.sniffer.Sniffer"
Start-JadeWindow sniffer-rental "jade.Boot -container -host ${lanHost} -port 1101 -local-host ${lanHost} -local-port 15006 -agents sniffer-rental:jade.tools.sniffer.Sniffer(rental-*)"
foreach($port in 15004,15005,15006){Wait-JadePort $port}
'Ready'
