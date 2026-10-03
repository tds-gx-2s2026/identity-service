package com.udesax.identity_service.controller;

final class VerificationEmailErrorHtml {

    private VerificationEmailErrorHtml() {}

    private static final String TEMPLATE = """
            <!doctype html>
            <html lang="es">
            <head>
              <meta charset="utf-8">
              <meta name="viewport" content="width=device-width, initial-scale=1">
              <title>{{TITLE}}</title>
              <style>
                * { box-sizing: border-box; }
                body {
                  margin: 0; min-height: 100vh; display: flex; align-items: center; justify-content: center;
                  padding: 28px; background: #F5F7FB; color: #101828;
                  font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, Helvetica, Arial, sans-serif;
                }
                main {
                  width: 100%; max-width: 440px; padding: 36px 28px; background: #FFFFFF;
                  border: 1px solid #E4E7EC; border-radius: 16px; text-align: center;
                }
                .icon {
                  width: 64px; height: 64px; margin: 0 auto 22px; border-radius: 50%;
                  background: #FEE4E2; display: flex; align-items: center; justify-content: center;
                }
                h1 { margin: 0 0 12px; font-size: 24px; font-weight: 800; line-height: 1.25; color: #101828; }
                p { margin: 0 0 16px; color: #475467; font-size: 16px; line-height: 24px; }
                .recovery-box {
                  margin-top: 24px; padding: 18px 20px; background: #F8FAFC; border: 1px solid #EAECF0;
                  border-radius: 12px; text-align: left;
                }
                .recovery-box h2 {
                  margin: 0 0 10px; font-size: 14px; font-weight: 700; color: #344054; text-transform: uppercase; letter-spacing: 0.05em;
                }
                .recovery-box ul {
                  margin: 0; padding-left: 20px; color: #475467; font-size: 14px; line-height: 22px;
                }
                .recovery-box li {
                  margin-bottom: 8px;
                }
                .recovery-box li:last-child {
                  margin-bottom: 0;
                }
              </style>
            </head>
            <body>
            <main>
              <div class="icon" aria-hidden="true">
                <svg width="32" height="32" viewBox="0 0 24 24" fill="none" stroke="#D92D20" stroke-width="2.5" stroke-linecap="round" stroke-linejoin="round">
                  <circle cx="12" cy="12" r="10"/>
                  <line x1="12" y1="8" x2="12" y2="12"/>
                  <line x1="12" y1="16" x2="12.01" y2="16"/>
                </svg>
              </div>
              <h1>{{HEADING}}</h1>
              <p>{{DESCRIPTION}}</p>
              <div class="recovery-box">
                <h2>¿Qué podés hacer?</h2>
                <ul>
                  {{RECOVERY_ITEMS}}
                </ul>
              </div>
            </main>
            </body>
            </html>
            """;

    // Plantilla de error compartida con la página de reseteo de contraseña (#234).
    // Los argumentos son textos fijos del servidor: no se les aplica escape.
    static String render(String title, String heading, String description, String recoveryItems) {
        return TEMPLATE.replace("{{TITLE}}", title)
                .replace("{{HEADING}}", heading)
                .replace("{{DESCRIPTION}}", description)
                .replace("{{RECOVERY_ITEMS}}", recoveryItems);
    }

    static final String INVALID_OR_USED_TOKEN_HTML = render(
            "Enlace no válido - UdeSA-X",
            "El enlace no es válido o ya fue utilizado",
            "Este enlace de verificación no es válido o ya fue utilizado para confirmar tu cuenta.",
            """
            <li>Si ya habías confirmado tu cuenta, podés volver a la aplicación e iniciar sesión.</li>
            <li>Si aún no la confirmaste, abrí la aplicación e intentá iniciar sesión para solicitar un nuevo correo de verificación.</li>
            """.trim());

    static final String EXPIRED_TOKEN_HTML = render(
            "Enlace expirado - UdeSA-X",
            "El enlace de verificación expiró",
            "El tiempo para utilizar este enlace ha vencido por motivos de seguridad.",
            """
            <li>Podés solicitar un nuevo enlace de verificación abriendo la aplicación e intentando iniciar sesión con tu cuenta.</li>
            """.trim());

    static final String MISSING_TOKEN_HTML = render(
            "Enlace incompleto - UdeSA-X",
            "Enlace de verificación incompleto",
            "No se encontró un token de verificación en el enlace recibido.",
            """
            <li>Asegurate de abrir o copiar el enlace completo desde tu correo electrónico.</li>
            <li>También podés abrir la aplicación e iniciar sesión para solicitar un nuevo correo de verificación.</li>
            """.trim());

    static final String SERVICE_UNAVAILABLE_HTML = render(
            "Servicio no disponible - UdeSA-X",
            "Servicio temporalmente no disponible",
            "No pudimos verificar tu correo en este momento debido a un inconveniente técnico temporal.",
            """
            <li>Por favor, intentá nuevamente en unos minutos abriendo el enlace otra vez.</li>
            """.trim());
}
