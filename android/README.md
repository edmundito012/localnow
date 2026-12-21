# LocalNow Android

Demo Kotlin + Jetpack Compose contra la API del repositorio. Usa un emulador
Android y el backend local. La compilación debug permite HTTP hacia 10.0.2.2;
utiliza únicamente cuentas y datos ficticios. El token vive en memoria.

## Arranque en Windows

1. Desde la raíz de LocalNow, con Docker Desktop activo y JDK 21 para el backend:

   Si `5432` está ocupado, configura un puerto libre para PostgreSQL y la URL
   del backend en la misma consola, antes de ejecutar `docker compose`:

   ```powershell
   $env:POSTGRES_PORT = '55433'
   $env:DB_URL = 'jdbc:postgresql://localhost:55433/localnow'
   ```

   ```powershell
   docker compose up -d --wait postgres
   if ($LASTEXITCODE -ne 0) { throw 'PostgreSQL no ha arrancado.' }
   $env:SERVER_PORT = '8081'
   $env:JWT_SECRET = ([Guid]::NewGuid().ToString('N') + [Guid]::NewGuid().ToString('N'))
   Set-Location backend
   .\gradlew.bat bootRun
   ```

2. Deja abierto el backend. Desde otra consola, situada en la raíz, ejecuta:

   ```powershell
   $health = Invoke-RestMethod 'http://localhost:8081/actuator/health'
   if ($health.status -ne 'UP') { throw 'El backend no está listo.' }
   .\android\setup-demo.ps1
   ```

3. Abre la carpeta `android` como proyecto en Android Studio. Instala el SDK 35,
   selecciona JDK 17 o 21 como JVM de Gradle y arranca un emulador (API 26 o superior).
   Selecciona la configuración `app` y pulsa Run.

Para compilar sin lanzar el emulador, abre una consola en `android`, configura
`JAVA_HOME` con un JDK 17 o 21 y proporciona el SDK mediante `local.properties` o
`ANDROID_HOME`. Ejecuta `.\gradlew.bat :app:assembleDebug`.

## Recorrido

1. Entra con la cuenta cliente. Elige la categoría, fecha y hora de Madrid, escribe una descripción y publica.
2. Cierra sesión, entra con la cuenta profesional y acepta la solicitud recién publicada.
3. Vuelve a entrar como cliente. En **Mis solicitudes** aparecerá **Reserva confirmada**.

La demo usa coordenadas de ejemplo en Madrid, 60 minutos y 50 euros.
El script configura la cuenta profesional de prueba para Fontanería, Electricidad
y Cerrajería. Si creaste las cuentas antes de este cambio, vuelve a ejecutar el script. El horario inicial es mañana a las 11:00 (hora de Madrid).
Para la demo, elige una cita futura de 09:00 a 17:00 para que los 60 minutos
queden dentro de la disponibilidad del profesional (09:00 a 18:00). Para repetir el
recorrido en el mismo horario, usa nuevas cuentas de prueba: la cuenta profesional
anterior ya tendrá una reserva en esa franja. El backend se ejecuta en el host;
el emulador usa `10.0.2.2:8081`.
