#!/bin/bash
# Android de verdad (emulador), con un Firebase de mentira. Uso: prueba.sh <api>
P=es.inter2011.app; MAL=0; O=$PWD/salida; mkdir -p "$O"
node prueba/nube.js > "$O/nube.log" 2>&1 & 
put(){ curl -s -X PUT "localhost:9000/ctl/$1" -d "$2"; }
notis(){ adb shell dumpsys notification --noredact | tr -d '\r' | awk '/Notification List:/{f=1} /mArchive|Notification attention state/{f=0} f' | grep -E "NotificationRecord\(|android.title=|android.text=" | grep -A2 "pkg=$P"; }
espera(){ local n="$1" re="$2" s="${3:-20}"; for ((i=0;i<s;i++)); do notis | grep -qE "$re" && { echo "ok   $n (${i}s)"; return; }; sleep 1; done; echo "MAL  $n: no sale /$re/"; notis; MAL=1; }
sin(){ sleep "${3:-4}"; if notis | grep -qE "$2"; then echo "MAL  $1: sale /$2/"; MAL=1; else echo "ok   $1"; fi; }
servicio(){ adb shell dumpsys activity services $P | grep -c "isForeground=true"; }
ms(){ echo $(($(adb shell date +%s | tr -d '\r')*1000)); }
gol(){ echo "{\"t\":\"$1\",\"id\":\"$2\",\"dev\":\"$3\",\"at\":$(ms),\"m\":12,\"s\":\"$4\",\"n\":3}"; }
parte(){ local gl=$1 gv=$2; shift 2; local IFS=,; put partidos/$K "{\"k\":\"$K\",\"rival\":\"CD La Sierra\",\"estado\":\"1T\",\"gl\":$gl,\"gv\":$gv,\"nom\":{\"3\":\"Pablo\"},\"ev\":[{\"t\":\"p\",\"id\":\"ini\"},$*]}" >/dev/null; }
K=2027-01-10
adb root >/dev/null; sleep 3; adb wait-for-device
adb shell settings put global auto_time 0; adb shell cmd alarm set-timezone Europe/Madrid; sleep 1; adb shell date
adb install -r app/build/outputs/apk/debug/app-debug.apk
[ "$1" -ge 33 ] && adb shell pm grant $P android.permission.POST_NOTIFICATIONS
adb logcat -c
echo "== API $1: partido empezado a mano, móvil bloqueado y en reposo profundo"
adb shell am start -W -n $P/.MainActivity >/dev/null; sleep 12
[ "$(servicio)" = 0 ] && echo "ok   sin partido no hay aviso fijo" || { echo "MAL  servicio sin partido"; MAL=1; }
adb shell dumpsys alarm | grep -A3 "$P" | head -8
put horas/$K "{\"t\":$(ms),\"man\":1}"
adb shell am force-stop com.google.android.youtube 2>/dev/null
adb shell am start -n $P/.MainActivity >/dev/null; adb shell input keyevent HOME; sleep 1
adb shell am broadcast -n $P/.Avisos --receiver-foreground >/dev/null
espera "aviso fijo" "Inter 0-0 CD La Sierra"
adb shell am stack list >/dev/null 2>&1; adb shell input keyevent SLEEP; sleep 2
adb shell dumpsys battery unplug; adb shell dumpsys deviceidle force-idle
A=$(gol gol a otro 1-0); parte 1 0 "$A"
espera "gol del Inter bloqueado y en reposo" "Pablo 12' · Inter 1-0"
B=$(gol golr b otro 1-1); parte 1 1 "$A" "$B"; espera "gol del rival" "Gol de CD La Sierra"
espera "marcador del aviso fijo" "title=.*Inter 1-1 CD La Sierra"
adb shell input keyevent WAKEUP; sleep 2; adb exec-out screencap -p > "$O/bloqueo-$1.png"
parte 1 0 "$A"; sin "deshacer lo retira" "Gol de CD La Sierra"
YO=$(adb shell "cat /data/data/$P/shared_prefs/avisos.xml" | grep -o 'movil">[^<]*' | cut -d'>' -f2)
parte 2 0 "$A" "$(gol gol c "$YO" 2-0)"; sin "el gol propio no avisa ($YO)" "text=.*Inter 2-0 "
adb shell wm dismiss-keyguard; adb shell cmd statusbar expand-notifications; sleep 3; adb exec-out screencap -p > "$O/avisos-$1.png"; adb shell cmd statusbar collapse
put partidos/$K null >/dev/null; put horas/$K null; sin "cancelar el partido lo quita todo" "$P" 6
[ "$(servicio)" = 0 ] && echo "ok   servicio parado" || { echo "MAL  sigue el servicio"; MAL=1; }
adb shell dumpsys deviceidle unforce >/dev/null
echo "== API $1: app cerrada, llega la hora del partido"
adb shell input keyevent HOME; sleep 1; adb shell am kill $P; sleep 1; adb shell pidof $P && echo "(proceso vivo todavía)" || echo "ok   app cerrada"
adb shell input keyevent SLEEP; adb shell dumpsys deviceidle force-idle >/dev/null
adb shell "date -u 011016542027.30" ; adb shell am broadcast -a android.intent.action.TIME_SET >/dev/null
dump(){ adb shell dumpsys alarm | grep -B1 -A6 "$P" | grep -E "origWhen|tag=|whenElapsed" | head -4; adb shell dumpsys alarm | grep -m1 nowRTC; adb logcat -d | grep -iE "inter2011" | grep -vE "chromium|WebView|cr_" | tail -25; }
echo "(alarma pendiente)"; dump | head -5
espera "se conecta solo" "CD La Sierra" 200
adb shell date; [ $MAL = 1 ] && dump; parte 1 0 "$(gol gol z otro 1-0)"; espera "gol con la app sin abrir" "Pablo 12' · Inter 1-0"
echo "== API $1: el sistema mata la app durante el partido"
PID=$(adb shell pidof $P); adb shell kill -9 $PID; sleep 1
espera "vuelve solo" "Inter 1-0 CD La Sierra" 60; sleep 3
parte 1 1 "$(gol gol z otro 1-0)" "$(gol golr y otro 1-1)"; espera "gol después de revivir" "Gol de CD La Sierra" 60
adb shell dumpsys activity services $P | grep -iE "foreground|types=" | head -5
adb logcat -d | grep -E "AndroidRuntime|ForegroundService.*NotAllowed|$P.*Exception" | head -20
adb logcat -d | grep -E "chromium.*CONSOLE" | grep -vE "Mixed|ERR_" | head -5 | sed "s/^/(consola) /"
for i in bloqueo avisos; do ffmpeg -v error -y -i "$O/$i-$1.png" -vf scale=440:-1 -q:v 7 "$O/$i.jpg" || python3 -c "import sys;from PIL import Image;im=Image.open(sys.argv[1]).convert('RGB');im.thumbnail((440,1000));im.save(sys.argv[2],quality=60)" "$O/$i-$1.png" "$O/$i.jpg"; echo "IMG $i $(base64 -w0 "$O/$i.jpg")"; done
exit $MAL
