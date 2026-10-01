#!/usr/bin/env bash
# Imprime el número del gate de cobertura: instrucciones cubiertas de la lógica
# de negocio, con las MISMAS exclusiones que jacoco:check en pom.xml (bootstrap,
# dto, controllers y adapters de I/O). Lo usan el resumen del job unit y el
# badge del README (udesa-x#220). Si cambian las exclusiones del pom, cambiarlas
# también acá.
# Uso: jacoco-gate-coverage.sh <jacoco.csv>
set -euo pipefail
export LC_ALL=C # punto decimal en printf, sin importar el locale

csv=${1:?uso: jacoco-gate-coverage.sh <jacoco.csv>}

awk -F, '
  NR > 1 {
    pkg = $2; cls = $3
    if (pkg ~ /^com\.udesax\.identity_service\.(dto|controller)(\.|$)/) next
    if (cls == "IdentityServiceApplication") next
    if (cls ~ /^LocalImageStorage/ || cls ~ /^Smtp/) next
    missed += $4; covered += $5
  }
  END {
    if (missed + covered == 0) {
      print "jacoco.csv no tiene instrucciones medibles" > "/dev/stderr"
      exit 1
    }
    printf "%.2f\n", 100 * covered / (missed + covered)
  }
' "$csv"
