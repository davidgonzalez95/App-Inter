# App Inter 2011

App Android del Inter de Mitente (escudo Inter 2011). Es un WebView con la app web en `app/src/main/assets/`.

Cada push a `main` compila el APK con GitHub Actions. Descarga directa del último APK: https://github.com/davidgonzalez95/App-Inter/releases/latest/download/Inter2011.apk

## Datos compartidos

La convocatoria, la plantilla y los partidos con sus goles se guardan en Firebase Realtime Database, bajo `equipos/inter`. Está abierta a propósito: no hay que identificarse. `firebase/database.rules.json` son las reglas recomendadas (limitan el formato e impiden borrarlo todo de golpe); se pegan a mano en la consola de Firebase, no se publican solas.
