$ErrorActionPreference = 'Stop'
$api = 'http://localhost:8081/api/v1'
$suffix = [Guid]::NewGuid().ToString('N').Substring(0, 10)
$password = [Guid]::NewGuid().ToString('N') + 'aA1!'
$customerEmail = "customer-$suffix@example.test"
$professionalEmail = "professional-$suffix@example.test"

function Invoke-DemoApi($Method, $Path, $Payload, $Token = $null) {
    $request = @{
        Uri = "$api/$Path"
        Method = $Method
        ContentType = 'application/json'
        Body = ($Payload | ConvertTo-Json -Depth 6)
    }
    if ($Token) { $request.Headers = @{ Authorization = "Bearer $Token" } }
    Invoke-RestMethod @request
}

Invoke-DemoApi Post 'auth/register' @{ email = $customerEmail; password = $password } | Out-Null
Invoke-DemoApi Post 'auth/register' @{ email = $professionalEmail; password = $password } | Out-Null
$session = Invoke-DemoApi Post 'auth/login' @{ email = $professionalEmail; password = $password }

# A synthetic identifier required by the local API. The demo sends no messages.
$phone = '+1999' + ('{0:D7}' -f (Get-Random -Minimum 0 -Maximum 10000000))
Invoke-DemoApi Post 'professionals/me' @{
    displayName = 'Profesional LocalNow'
    phone = $phone
} $session.accessToken | Out-Null

$session = Invoke-DemoApi Post 'auth/login' @{ email = $professionalEmail; password = $password }
if ('PROFESSIONAL' -notin $session.roles) { throw 'El servidor no ha asignado el rol PROFESSIONAL.' }
Invoke-DemoApi Put 'professionals/me/categories' @{ categoryCodes = @('PLUMBING', 'ELECTRICAL', 'LOCKSMITH') } $session.accessToken | Out-Null
Invoke-DemoApi Put 'professionals/me/location' @{
    latitude = 40.4168
    longitude = -3.7038
    serviceRadiusMeters = 10000
} $session.accessToken | Out-Null

$days = @('MONDAY', 'TUESDAY', 'WEDNESDAY', 'THURSDAY', 'FRIDAY', 'SATURDAY', 'SUNDAY')
$slots = @($days | ForEach-Object {
    @{ dayOfWeek = $_; startTime = '09:00'; endTime = '18:00' }
})
Invoke-DemoApi Put 'professionals/me/availability' @{
    timeZone = 'Europe/Madrid'
    slots = $slots
} $session.accessToken | Out-Null

Write-Output "Cliente:      $customerEmail"
Write-Output "Profesional:  $professionalEmail"
Write-Output "Contraseña de las dos cuentas de prueba: $password"
