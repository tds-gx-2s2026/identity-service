package com.udesax.identity_service.controller;

import org.springframework.web.util.HtmlUtils;

// Páginas HTML del reseteo de contraseña desde el navegador (#234). Mismo estilo
// que las de verificación de email: HTML server-side, sin JS ni recursos externos.
final class PasswordResetHtml {

    private PasswordResetHtml() {}

    // El navegador llega por el Gateway (/api/identity/auth/reset-password) o
    // directo al servicio (/auth/reset-password): una ruta relativa al documento
    // actual resuelve bien en los dos casos sin configurar la URL pública.
    static final String FORM_ACTION = "reset-password";

    private static final String FORM_TEMPLATE = """
            <!doctype html>
            <html lang="es">
            <head>
              <meta charset="utf-8">
              <meta name="viewport" content="width=device-width, initial-scale=1">
              <title>Nueva contraseña - UdeSA-X</title>
              <style>
                * { box-sizing: border-box; }
                body {
                  margin: 0; min-height: 100vh; display: flex; align-items: center; justify-content: center;
                  padding: 28px; background: #F5F7FB; color: #101828;
                  font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, Helvetica, Arial, sans-serif;
                }
                main {
                  width: 100%; max-width: 440px; padding: 36px 28px; background: #FFFFFF;
                  border: 1px solid #E4E7EC; border-radius: 16px;
                }
                h1 { margin: 0 0 12px; font-size: 24px; font-weight: 800; line-height: 1.25; text-align: center; }
                p { margin: 0 0 20px; color: #475467; font-size: 16px; line-height: 24px; text-align: center; }
                label { display: block; margin: 0 0 6px; font-size: 14px; font-weight: 600; color: #344054; }
                input[type=password] {
                  width: 100%; margin: 0 0 16px; padding: 12px 14px; font-size: 16px; color: #101828;
                  border: 1px solid #D0D5DD; border-radius: 10px; background: #FFFFFF;
                }
                input[type=password]:focus { outline: 2px solid #2457D6; outline-offset: 1px; border-color: #2457D6; }
                button {
                  width: 100%; margin-top: 4px; padding: 13px 16px; font-size: 16px; font-weight: 700;
                  color: #FFFFFF; background: #2457D6; border: 0; border-radius: 10px; cursor: pointer;
                }
                .hint { margin: -8px 0 16px; color: #667085; font-size: 13px; line-height: 20px; text-align: left; }
                .alert {
                  margin: 0 0 20px; padding: 12px 14px; background: #FEF3F2; border: 1px solid #FECDCA;
                  border-radius: 10px; color: #B42318; font-size: 14px; line-height: 20px;
                }
              </style>
            </head>
            <body>
            <main>
              <h1>Elegí una nueva contraseña</h1>
              <p>Después vas a poder iniciar sesión en la app con ella.</p>
              {{ERROR}}
              <form method="post" action="{{ACTION}}">
                <input type="hidden" name="token" value="{{TOKEN}}">
                <label for="newPassword">Nueva contraseña</label>
                <input id="newPassword" name="newPassword" type="password" autocomplete="new-password" required minlength="8">
                <p class="hint">Al menos 8 caracteres, una mayúscula y un número. Tiene que ser distinta de la actual.</p>
                <label for="confirmNewPassword">Repetí la nueva contraseña</label>
                <input id="confirmNewPassword" name="confirmNewPassword" type="password" autocomplete="new-password" required minlength="8">
                <button type="submit">Guardar contraseña</button>
              </form>
            </main>
            </body>
            </html>
            """;

    // Escapa todo valor interpolado (token y mensaje): el token viene de la URL.
    // Con UTF-8 solo se escapan los caracteres especiales de HTML, no las tildes.
    private static final String UTF_8 = "UTF-8";

    static String form(String token, String errorMessage) {
        String error = errorMessage == null
                ? ""
                : "<div class=\"alert\" role=\"alert\">" + HtmlUtils.htmlEscape(errorMessage, UTF_8) + "</div>";
        return FORM_TEMPLATE
                .replace("{{ERROR}}", error)
                .replace("{{ACTION}}", FORM_ACTION)
                .replace("{{TOKEN}}", HtmlUtils.htmlEscape(token, UTF_8));
    }

    static final String SUCCESS_HTML = """
            <!doctype html>
            <html lang="es">
            <head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
            <title>Contraseña actualizada - UdeSA-X</title>
            <style>
              * { box-sizing: border-box; }
              body {
                margin: 0; min-height: 100vh; display: flex; align-items: center; justify-content: center;
                padding: 28px; background: #F5F7FB; color: #101828;
                font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, Helvetica, Arial, sans-serif;
              }
              main {
                width: 100%; max-width: 420px; padding: 36px 28px; background: #FFFFFF;
                border: 1px solid #E4E7EC; border-radius: 16px; text-align: center;
              }
              .icon {
                width: 64px; height: 64px; margin: 0 auto 22px; border-radius: 50%;
                background: #2457D6; display: flex; align-items: center; justify-content: center;
              }
              h1 { margin: 0 0 12px; font-size: 28px; font-weight: 800; line-height: 1.2; }
              p { margin: 0; color: #475467; font-size: 17px; line-height: 26px; }
            </style></head>
            <body><main>
            <div class="icon" aria-hidden="true"><svg width="32" height="32" viewBox="0 0 24 24" fill="none" \
            stroke="#FFFFFF" stroke-width="3" stroke-linecap="round" stroke-linejoin="round">\
            <polyline points="20 6 9 17 4 12"/></svg></div>
            <h1>Tu contraseña se actualizó</h1>
            <p>Ya podés iniciar sesión en la app con tu nueva contraseña. Por seguridad, cerramos las sesiones abiertas.</p>
            </main></body>
            </html>
            """;

    private static final String REQUEST_NEW_LINK_ITEM =
            "<li>Abrí la app, tocá «Olvidé mi contraseña» en el inicio de sesión y pedí un nuevo enlace.</li>";

    static final String INVALID_OR_USED_TOKEN_HTML = VerificationEmailErrorHtml.render(
            "Enlace no válido - UdeSA-X",
            "El enlace no es válido o ya fue utilizado",
            "Este enlace para restablecer la contraseña no es válido o ya se usó. Cada enlace sirve una sola vez.",
            REQUEST_NEW_LINK_ITEM + "\n"
                    + "<li>Si ya cambiaste tu contraseña con este enlace, podés iniciar sesión en la app.</li>");

    static final String EXPIRED_TOKEN_HTML = VerificationEmailErrorHtml.render(
            "Enlace expirado - UdeSA-X",
            "El enlace para restablecer la contraseña expiró",
            "Por seguridad, el enlace vence a los 10 minutos de pedirlo.",
            REQUEST_NEW_LINK_ITEM);

    static final String MISSING_TOKEN_HTML = VerificationEmailErrorHtml.render(
            "Enlace incompleto - UdeSA-X",
            "Enlace incompleto",
            "No se encontró el token en el enlace recibido.",
            "<li>Asegurate de abrir el enlace completo desde tu correo electrónico.</li>\n" + REQUEST_NEW_LINK_ITEM);

    static final String SERVICE_UNAVAILABLE_HTML = VerificationEmailErrorHtml.render(
            "Servicio no disponible - UdeSA-X",
            "Servicio temporalmente no disponible",
            "No pudimos procesar tu pedido en este momento debido a un inconveniente técnico temporal.",
            "<li>Por favor, intentá nuevamente en unos minutos abriendo el enlace otra vez.</li>");
}
