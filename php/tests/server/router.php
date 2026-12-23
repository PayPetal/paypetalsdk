<?php

// Router for `php -S` used by HttpTest. Records each request to a log file next to this script.
declare(strict_types=1);

$log = getenv('PP_TEST_LOG') ?: sys_get_temp_dir() . '/pp-test-requests.log';
$path = parse_url($_SERVER['REQUEST_URI'], PHP_URL_PATH);
file_put_contents($log, json_encode([
    'method' => $_SERVER['REQUEST_METHOD'],
    'path' => $path,
    'auth' => $_SERVER['HTTP_AUTHORIZATION'] ?? null,
    'body' => file_get_contents('php://input'),
]) . "\n", FILE_APPEND);

header('Content-Type: application/json');
header('X-Request-Id: req_1');
switch ($path) {
    case '/api/auth/login':
        echo '{"status":"success","responseData":{"accessToken":"tok_http","expireAt":"2099-01-01T00:00:00.000+00:00"}}';
        break;
    case '/api/v1/account/payout-wallet':
        echo '{"status":"success","responseCode":"00","responseData":{"id":"pw","balance":99999999999999999.99,"currency":"NGN"}}';
        break;
    case '/api/v1/payouts/po_slow/authorize':
        sleep(2);
        echo '{"status":"success","responseData":{"id":"po_slow","status":"PROCESSING"}}';
        break;
    case '/api/v1/payouts/po_redirect':
        header('Location: https://attacker.example/steal', true, 302);
        break;
    default:
        http_response_code(404);
        echo '{"status":"error","responseData":{"type":"resource_not_found","code":"endpoint_not_found","message":"Not found"}}';
}
