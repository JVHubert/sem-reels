#!/usr/bin/env bash
# Teste de ponta a ponta no emulador: abre o banco de mentira e confere se o Sem Reels desliga e religa.
set -u
APP=io.github.jvhubert.semreels
SERV=$APP/$APP.Servico
BANCO=com.nu.production
FALHAS=0

ligado() { adb shell settings get secure enabled_accessibility_services | grep -q "$APP"; }
esperar() { # esperar <ligado|desligado> <segundos> <nome>
  local i
  for i in $(seq 1 "$2"); do
    if [ "$1" = ligado ]; then ligado && { echo "OK    $3 (${i}s)"; return; }
    else ligado || { echo "OK    $3 (${i}s)"; return; }; fi
    sleep 1
  done
  echo "FALHA $3"; FALHAS=$((FALHAS + 1))
}
conferir() { if [ "$1" = ligado ]; then ligado; else ! ligado; fi && echo "OK    $2" || { echo "FALHA $2"; FALHAS=$((FALHAS + 1)); }; }
abrir_banco() { adb shell am force-stop $BANCO; adb logcat -c; adb shell am start -W -n $BANCO/bancofalso.Tela >/dev/null; }
casa() { adb shell input keyevent KEYCODE_HOME; }

adb root; adb wait-for-device; sleep 3
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r bancofalso/build/outputs/apk/debug/bancofalso-debug.apk
adb shell pm grant $APP android.permission.WRITE_SECURE_SETTINGS
adb shell pm grant $APP android.permission.POST_NOTIFICATIONS
adb shell appops set $APP GET_USAGE_STATS allow
adb shell dumpsys deviceidle whitelist +$APP
adb shell settings put secure enabled_accessibility_services $SERV
adb shell settings put secure accessibility_enabled 1
sleep 5
adb shell dumpsys accessibility | grep -i "Bound services"

echo "== 1. abrir o banco pelo icone normal"
abrir_banco
esperar desligado 5 "desliga ao abrir"
sleep 3; adb logcat -d -s BANCOFALSO:I
sleep 40
conferir desligado "continua desligado com o banco aberto por 40 s"
adb shell dumpsys notification --noredact | grep -m1 "Sem Reels desligado" || { echo "FALHA notificacao"; FALHAS=$((FALHAS + 1)); }

echo "== 2. sair e voltar rapido, depois sair de vez"
casa; sleep 15
conferir desligado "folga de 30 s"
adb shell am start -n $BANCO/bancofalso.Tela >/dev/null; sleep 35
conferir desligado "voltar ao banco zera a contagem"
casa
esperar ligado 45 "religa depois de sair"
sleep 3
adb shell dumpsys accessibility | grep -i "Bound services"
adb shell dumpsys activity services $APP | grep -q VigiaBanco && { echo "FALHA vigia continuou rodando"; FALHAS=$((FALHAS + 1)); } || echo "OK    vigia encerrou"

echo "== 3. icone do Sem Reels: o banco nunca ve o servico"
adb shell am force-stop $BANCO; adb logcat -c
adb shell am start -n $APP/.AbrirBanco >/dev/null
sleep 6; adb logcat -d -s BANCOFALSO:I | tee /tmp/log.txt
grep -q "processo servicos=0" /tmp/log.txt && ! grep -q "servicos=[1-9]" /tmp/log.txt && echo "OK    banco abriu limpo" || { echo "FALHA banco viu o servico"; FALHAS=$((FALHAS + 1)); }

echo "== 4. Android fecha o app no meio"
adb shell "kill -9 \$(pidof $APP)"; sleep 5
casa
esperar ligado 90 "religa mesmo depois de o app ser fechado"

echo "== 5. apagar a tela com o banco aberto"
sleep 3; abrir_banco
esperar desligado 5 "desliga ao abrir de novo"
adb shell input keyevent KEYCODE_SLEEP
esperar ligado 60 "religa com a tela apagada"
adb shell input keyevent KEYCODE_WAKEUP; adb shell wm dismiss-keyguard

echo "== 6. reiniciar o celular com o banco aberto"
sleep 3; abrir_banco
esperar desligado 5 "desliga ao abrir (3)"
adb reboot; adb wait-for-device
until [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ]; do sleep 2; done
esperar ligado 90 "religa depois de reiniciar"

echo "== tela do app"
adb shell wm dismiss-keyguard; adb shell am start -W -n $APP/.MainActivity >/dev/null; sleep 4
adb exec-out screencap -p > tela1.png
adb shell input swipe 500 1500 500 500 300; sleep 2
adb exec-out screencap -p > tela2.png
adb logcat -d | grep -A15 "FATAL EXCEPTION" | head -40

echo "FALHAS: $FALHAS"
[ "$FALHAS" = 0 ]
