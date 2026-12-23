#!/usr/bin/env bash
# Запуск локальной демонстрации. Ctrl+C завершает все запущенные здесь процессы.
set -euo pipefail
cd -P "$(dirname "$0")"
root=$PWD
host=${JADE_HOST:-}
mapfile -t interfaces < <(ip -o -4 addr show up scope global | awk '{split($4,a,"/"); print $2, a[1]}')
fallback=
for entry in "${interfaces[@]}"; do
    read -r device address <<< "$entry"
    if [[ -n $host ]]; then
        if [[ $address == "$host" ]]; then fallback=$address; break; fi
    elif [[ $address =~ ^(10\.|192\.168\.|172\.(1[6-9]|2[0-9]|3[01])\.) ]]; then
        if [[ -e /sys/class/net/$device/device ]]; then fallback=$address; break; fi
        if [[ -z $fallback ]]; then fallback=$address; fi
    fi
done
host=${fallback:?Укажите в JADE_HOST локальный IPv4-адрес сетевого адаптера}
echo "Сервер доставки JADE $host:1100, аренда $host:1101"
: "${DISPLAY:?Запустите скрипт из графического сеанса}"
for port in 1100 1101 7780 7781 15004 15005 15006; do
    if ss -H -ltn "sport = :$port" | grep -q LISTEN; then
        echo "Порт $port уже занят. Проверьте запущенные экземпляры JADE." >&2
        exit 1
    fi
done
mvn -q compile
if ! classpath=$(mvn -q -Dstyle.color=never exec:exec -Dexec.executable=/bin/echo '-Dexec.args=%classpath' |
    sed -r 's/\x1B\[[0-9;]*m//g' | grep -F "$root/target/classes"); then
    echo "Не удалось получить classpath Maven для $root/target/classes." >&2
    exit 1
fi
run=$(mktemp -d "$root/target/jade.XXXXXX")
echo "Журналы JADE: $run"
pids=()
stop_all() {
    trap - EXIT INT TERM
    for pid in "${pids[@]}"; do
        kill "$pid" 2>/dev/null || true
    done
    wait || true
}
trap stop_all EXIT
trap 'exit 130' INT TERM
launch() {
    local name=$1
    shift
    mkdir "$run/$name"
    if [[ "$name" == sniffer-delivery ]]; then
        echo 'preload=dispatcher;optimizer-*;order-*;vehicle-*;store-*;time-window-*' > "$run/$name/sniffer.properties"
    fi
    ln -s "$root/data" "$run/$name/data"
    (
        cd "$run/$name"
        exec java --add-exports=java.xml/com.sun.org.apache.xerces.internal.jaxp=ALL-UNNAMED -cp "$classpath" "$@"
    ) >"$run/$name.log" 2>&1 &
    pids+=("$!")
}
wait_for_port() {
    local port=$1
    for ((attempt=0; attempt<100; attempt++)); do
        if ss -H -ltn "sport = :$port" | grep -q LISTEN; then return; fi
        sleep 0.3
    done
    echo "Не открылся порт $port. Проверьте журналы в $run." >&2
    exit 1
}
launch rental -Djade.platform.id=rental -Djade.rma=true -Djade.mtp.url=http://$host:7781/acc \
    com.delivery.Main --rental-platform --gui --host=$host --port=1101
launch delivery -Djade.platform.id=delivery -Djade.rma=true -Djade.mtp.url=http://$host:7780/acc \
    -Drental.platform.id=rental -Drental.mtp.url=http://$host:7781/acc \
    com.delivery.Main --gui --start --remote-rental --host=$host --port=1100
wait_for_port 1100
wait_for_port 1101
wait_for_port 7781
wait_for_port 7780
launch client -Djade.local.port=15004 com.delivery.Main --gui --start --role=client --host=$host --port=1100
launch sniffer-delivery jade.Boot -container -host "$host" -port 1100 -local-host "$host" -local-port 15005 \
    -agents 'sniffer-delivery:jade.tools.sniffer.Sniffer'
launch sniffer-rental jade.Boot -container -host "$host" -port 1101 -local-host "$host" -local-port 15006 \
    -agents 'sniffer-rental:jade.tools.sniffer.Sniffer(rental-*)'
for port in 15004 15005 15006; do wait_for_port "$port"; done
echo 'Окна запущены. Для остановки всех процессов нажмите Ctrl+C.'
wait
