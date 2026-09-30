#!/usr/bin/env bash
# Tests de jacoco-gate-coverage.sh (udesa-x#220): el número tiene que aplicar
# las mismas exclusiones que jacoco:check en pom.xml. Corre en CI en cada PR.
# Uso: .github/scripts/jacoco-gate-coverage.test.sh
set -uo pipefail

script="$(cd "$(dirname "$0")" && pwd)/jacoco-gate-coverage.sh"
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
failures=0

check() { # check <descripción> <esperado> <comando...>
  local name=$1 expected=$2 actual
  shift 2
  actual=$("$@" 2>/dev/null) || actual="error"
  if [ "$actual" = "$expected" ]; then
    echo "ok   - $name"
  else
    echo "FAIL - $name: esperado '$expected', obtenido '$actual'"
    failures=$((failures + 1))
  fi
}

header=GROUP,PACKAGE,CLASS,INSTRUCTION_MISSED,INSTRUCTION_COVERED,BRANCH_MISSED,BRANCH_COVERED
pkg=com.udesax.identity_service
# Solo cuentan UserService (10/90) y dtox.Report (30/70): 160 de 200 = 80.00.
# Cada fila excluida tiene 0 instrucciones cubiertas, así que si alguna
# exclusión se pierde el número baja.
cat >"$tmp/jacoco.csv" <<CSV
$header
identity-service,$pkg.service,UserService,10,90,0,0
identity-service,$pkg.dtox,Report,30,70,0,0
identity-service,$pkg.dto,LoginRequest,50,0,0,0
identity-service,$pkg.dto.admin,SuspendRequest,50,0,0,0
identity-service,$pkg.controller,UserController,50,0,0,0
identity-service,$pkg.controller.admin,AdminUserController,50,0,0,0
identity-service,$pkg,IdentityServiceApplication,50,0,0,0
identity-service,$pkg.service,LocalImageStorage,50,0,0,0
identity-service,$pkg.service,LocalImageStorage.new Runnable() {...},50,0,0,0
identity-service,$pkg.service,SmtpVerificationEmailSender,50,0,0,0
CSV
check "aplica las exclusiones de jacoco:check" 80.00 "$script" "$tmp/jacoco.csv"

echo "$header" >"$tmp/empty.csv"
check "un reporte sin clases falla" error "$script" "$tmp/empty.csv"
check "un reporte inexistente falla" error "$script" "$tmp/no-existe.csv"

if [ "$failures" -ne 0 ]; then
  echo "$failures test(s) fallaron"
  exit 1
fi
echo "jacoco-gate-coverage.sh: todos los tests pasaron"
