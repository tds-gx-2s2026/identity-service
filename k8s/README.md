# Activación con Gateway (#191/#202/#203)

MEDIA_PUBLIC_PREFIX se activa junto con la base única de Mobile/Backoffice. El servicio sigue sirviendo /media; Gateway reescribe la ruta pública. Las llamadas internas usan URLs de Service y X-Internal-Api-Key. ConfigMaps no contienen secretos; renderizar las credenciales desde el entorno, sin commitear el resultado.

Estos manifiestos no se despliegan automáticamente y requieren aprobación de Mati. Reemplazar placeholders de infraestructura, verificar almacenamiento durable (#204) y ejecutar smoke en el entorno antes del cierre.
