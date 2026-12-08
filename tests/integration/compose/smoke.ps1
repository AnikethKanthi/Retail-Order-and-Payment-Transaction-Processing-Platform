param([string]$BaseUrl = 'http://127.0.0.1:8080')

$ErrorActionPreference = 'Stop'
$base = $BaseUrl.TrimEnd('/')
$customer = '7f903c1d-b3d7-4c87-9427-89f65331d21e'

$health = Invoke-WebRequest -Uri "$base/healthz" -UseBasicParsing -TimeoutSec 10
if ($health.StatusCode -ne 200) { throw 'Frontend health check failed.' }

$payload = @{
    customerId = $customer
    currency = 'USD'
    items = @(@{ sku = 'DEMO-SKU'; productName = 'Demo notebook'; quantity = 1; unitPrice = 10 })
} | ConvertTo-Json -Depth 4
$headers = @{ 'Idempotency-Key' = [guid]::NewGuid().ToString() }
$order = Invoke-RestMethod "$base/api/orders" -Method Post -ContentType 'application/json' -Headers $headers -Body $payload -TimeoutSec 10
if ($order.status -ne 'PENDING_PAYMENT') { throw 'The order did not start in PENDING_PAYMENT.' }

$deadline = (Get-Date).AddSeconds(60)
$payment = $null
$ready = $false
while ((Get-Date) -lt $deadline) {
    $attempts = Invoke-RestMethod "$base/payment-api/orders/$($order.id)/payments" -TimeoutSec 10
    if ($attempts.Count -gt 0) {
        $payment = $attempts[0]
        $readyUrl = "$base/api/orders/$($order.id)/checkout-payment/$($payment.id)"
        try {
            Invoke-WebRequest $readyUrl -UseBasicParsing -TimeoutSec 10 | Out-Null
            $ready = $true
            break
        } catch {
            if ([int]$_.Exception.Response.StatusCode -ne 409) { throw }
        }
    }
    Start-Sleep -Seconds 1
}
if (!$ready -or $payment.status -ne 'PENDING') {
    throw 'The checkout did not reserve stock and link a pending payment.'
}

$simulationUrl = "$base/payment-api/payments/$($payment.id)/simulate"
$completed = Invoke-RestMethod $simulationUrl -Method Post -ContentType 'application/json' -Body '{"outcome":"SUCCESS"}' -TimeoutSec 10
if ($completed.status -ne 'SUCCESS') { throw 'The simulated payment did not succeed.' }

$deadline = (Get-Date).AddSeconds(60)
do {
    $saved = Invoke-RestMethod "$base/api/orders/$($order.id)" -TimeoutSec 10
    if ($saved.status -eq 'CONFIRMED') { break }
    if ($saved.status -ne 'PENDING_PAYMENT') { throw "Unexpected lifecycle status: $($saved.status)" }
    Start-Sleep -Seconds 1
} while ((Get-Date) -lt $deadline)
if ($saved.status -ne 'CONFIRMED') { throw 'Kafka did not drive the order to CONFIRMED.' }

$history = Invoke-RestMethod "$base/api/customers/$customer/orders" -TimeoutSec 10
if ($history.content.id -notcontains $order.id) {
    throw 'The confirmed order did not appear in customer history.'
}

Write-Output "Compose checkout smoke test passed for order $($order.id)."
