#!/usr/bin/env python3
"""Prueba los bloques reales del workflow con credenciales ficticias, sin AWS."""
import json
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]
WORKFLOW = ROOT / ".github/workflows/deploy.yml"


def step_lines(name):
    lines = WORKFLOW.read_text().splitlines()
    start = lines.index("      - name: " + name)
    step = []
    for line in lines[start + 1:]:
        if line.startswith("      - name:"):
            break
        step.append(line)
    return step


def step_env(name):
    lines = step_lines(name)
    env_vars = {}
    collecting = False
    for line in lines:
        if line == "        env:":
            collecting = True
            continue
        if collecting:
            if line.startswith("        run:") or not line.startswith("          "):
                break
            key, val = line.strip().split(":", 1)
            env_vars[key.strip()] = val.strip()
    return env_vars


def run_block(name):
    lines = step_lines(name)
    block = []
    collecting = False
    for line in lines:
        if line == "        run: |":
            collecting = True
        elif collecting:
            block.append(line[10:])
    return "\n".join(block)


def require_yq(test_method):
    def wrapper(self, *args, **kwargs):
        if not shutil.which("yq"):
            if os.environ.get("CI") == "true":
                self.fail("yq no está instalado en entorno CI (CI=true)")
            self.skipTest("yq no está instalado")
        return test_method(self, *args, **kwargs)
    return wrapper


def secret_refs(container):
    refs = {}
    for entry in container["env"]:
        ref = entry.get("valueFrom", {}).get("secretKeyRef")
        if ref is not None:
            refs[entry["name"]] = (ref["name"], ref["key"])
    return refs


class DeployConfigTest(unittest.TestCase):
    def validate(self, **overrides):
        env = {
            "PATH": os.environ["PATH"], "IS_ROLLBACK": "false",
            "DATABASE_URL": "jdbc:postgresql://fake.invalid/identity_db",
            "DB_USERNAME": "identity_app", "DB_PASSWORD": "fake-app-password",
            "DB_MIGRATION_USERNAME": "identity_owner",
            "DB_MIGRATION_PASSWORD": "fake-migration-password",
        }
        env.update(overrides)
        result = subprocess.run(["bash", "-eu", "-o", "pipefail", "-c",
                                 run_block("Validar credenciales de base")],
                                env=env, capture_output=True, text=True)
        for password in (env["DB_PASSWORD"], env["DB_MIGRATION_PASSWORD"]):
            if password:
                self.assertNotIn(password, result.stdout + result.stderr)
        return result

    def test_credenciales_separadas(self):
        self.assertEqual(self.validate().returncode, 0)

    def test_falta_cada_secreto(self):
        for key in ("DATABASE_URL", "DB_USERNAME", "DB_PASSWORD",
                    "DB_MIGRATION_USERNAME", "DB_MIGRATION_PASSWORD"):
            with self.subTest(key=key):
                result = self.validate(**{key: ""})
                self.assertNotEqual(result.returncode, 0)
                self.assertIn(key, result.stdout + result.stderr)

    def test_usuarios_iguales(self):
        result = self.validate(DB_MIGRATION_USERNAME="identity_app")
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("distintos", result.stdout + result.stderr)

    def test_rollback_no_necesita_migrador(self):
        self.assertEqual(self.validate(IS_ROLLBACK="true", DB_MIGRATION_USERNAME="",
                                       DB_MIGRATION_PASSWORD="").returncode, 0)

    def test_mapeo_env_secrets(self):
        complete_env = step_env("Completar el Secret y el Deployment")
        expected_secrets = {
            "DATABASE_URL": "${{ secrets.DATABASE_URL }}",
            "DB_USERNAME": "${{ secrets.DB_USERNAME }}",
            "DB_PASSWORD": "${{ secrets.DB_PASSWORD }}",
            "DB_MIGRATION_USERNAME": "${{ secrets.DB_MIGRATION_USERNAME }}",
            "DB_MIGRATION_PASSWORD": "${{ secrets.DB_MIGRATION_PASSWORD }}",
            "JWT_SECRET": "${{ secrets.JWT_SECRET }}",
            "MAIL_PASSWORD": "${{ secrets.MAIL_PASSWORD }}",
            "INTERNAL_API_KEY": "${{ secrets.INTERNAL_API_KEY }}",
            "FEEDBACK_SUPPORT_RECIPIENTS": "${{ secrets.FEEDBACK_SUPPORT_RECIPIENTS }}",
            "BOOTSTRAP_SUPERADMIN_EMAIL": "${{ secrets.BOOTSTRAP_SUPERADMIN_EMAIL }}",
            "BOOTSTRAP_SUPERADMIN_USERNAME": "${{ secrets.BOOTSTRAP_SUPERADMIN_USERNAME }}",
            "BOOTSTRAP_SUPERADMIN_DISPLAY_NAME": "${{ secrets.BOOTSTRAP_SUPERADMIN_DISPLAY_NAME }}",
            "BOOTSTRAP_SUPERADMIN_PASSWORD": "${{ secrets.BOOTSTRAP_SUPERADMIN_PASSWORD }}",
        }
        for key, expected_val in expected_secrets.items():
            self.assertEqual(
                complete_env.get(key),
                expected_val,
                f"El mapeo env: de {key} en 'Completar el Secret y el Deployment' debe ser {expected_val}",
            )

        validate_env = step_env("Validar credenciales de base")
        for key in ("DATABASE_URL", "DB_USERNAME", "DB_PASSWORD",
                    "DB_MIGRATION_USERNAME", "DB_MIGRATION_PASSWORD"):
            self.assertEqual(
                validate_env.get(key),
                f"${{{{ secrets.{key} }}}}",
                f"El mapeo env: de {key} en 'Validar credenciales de base' debe ser ${{{{ secrets.{key} }}}}",
            )

    @require_yq
    def test_render_secret(self):
        secret_vars = {
            "DATABASE_URL": "jdbc:postgresql://test.invalid:5432/identity_db",
            "DB_USERNAME": "unique_app_user",
            "DB_PASSWORD": "unique_app_password",
            "DB_MIGRATION_USERNAME": "unique_migration_user",
            "DB_MIGRATION_PASSWORD": "unique_migration_password",
            "JWT_SECRET": "unique_jwt_secret",
            "MAIL_PASSWORD": "unique_mail_password",
            "INTERNAL_API_KEY": "unique_internal_api_key",
            "FEEDBACK_SUPPORT_RECIPIENTS": "support@example.invalid",
            "BOOTSTRAP_SUPERADMIN_EMAIL": "unique_admin@example.com",
            "BOOTSTRAP_SUPERADMIN_USERNAME": "unique_admin_user",
            "BOOTSTRAP_SUPERADMIN_DISPLAY_NAME": "Unique Admin Name",
            "BOOTSTRAP_SUPERADMIN_PASSWORD": "unique_admin_password",
            "OTEL_ENABLED": "true",
            "GRAFANA_OTLP_ENDPOINT": "https://telemetry.invalid/otlp",
            "GRAFANA_OTLP_AUTHORIZATION": "Basic ZmFrZTpmYWtl",
        }
        with tempfile.TemporaryDirectory() as directory:
            env = {"PATH": os.environ["PATH"], "RUNNER_TEMP": directory, **secret_vars}
            script = run_block("Completar el Secret y el Deployment")
            secret_script = script.split("CONFIG_HASH=")[0]
            subprocess.run(
                ["bash", "-eu", "-o", "pipefail", "-c", secret_script],
                env=env,
                cwd=ROOT,
                check=True,
            )
            secret_file = Path(directory) / "secret.yaml"
            self.assertTrue(secret_file.exists(), "secret.yaml debe ser generado")

            rendered = subprocess.run(
                ["yq", "-o=json"],
                text=True,
                capture_output=True,
                input=secret_file.read_text(),
                check=True,
            )
            secret_json = json.loads(rendered.stdout)
            string_data = secret_json.get("stringData", {})

            expected_mapping = {
                "otel-enabled": secret_vars["OTEL_ENABLED"],
                "otel-endpoint": secret_vars["GRAFANA_OTLP_ENDPOINT"],
                "otel-authorization": secret_vars["GRAFANA_OTLP_AUTHORIZATION"],
                "database-url": secret_vars["DATABASE_URL"],
                "db-username": secret_vars["DB_USERNAME"],
                "db-password": secret_vars["DB_PASSWORD"],
                "db-migration-username": secret_vars["DB_MIGRATION_USERNAME"],
                "db-migration-password": secret_vars["DB_MIGRATION_PASSWORD"],
                "jwt-secret": secret_vars["JWT_SECRET"],
                "mail-password": secret_vars["MAIL_PASSWORD"],
                "internal-api-key": secret_vars["INTERNAL_API_KEY"],
                "feedback-support-recipients": secret_vars["FEEDBACK_SUPPORT_RECIPIENTS"],
                "bootstrap-superadmin-email": secret_vars["BOOTSTRAP_SUPERADMIN_EMAIL"],
                "bootstrap-superadmin-username": secret_vars["BOOTSTRAP_SUPERADMIN_USERNAME"],
                "bootstrap-superadmin-display-name": secret_vars["BOOTSTRAP_SUPERADMIN_DISPLAY_NAME"],
                "bootstrap-superadmin-password": secret_vars["BOOTSTRAP_SUPERADMIN_PASSWORD"],
            }
            for key, expected_val in expected_mapping.items():
                self.assertEqual(
                    string_data.get(key),
                    expected_val,
                    f"La clave '{key}' en secret.yaml debe contener '{expected_val}', pero fue '{string_data.get(key)}'",
                )

            for var_name in secret_vars:
                self.assertIn(
                    f"${{{var_name}}}",
                    secret_script,
                    f"El comando envsubst debe listar ${{{var_name}}} para que no se pierda la sustitución",
                )

    @require_yq
    def test_render_deploy_rollback_y_manifiesto_pre253(self):
        source = subprocess.run(["yq", "-o=json", ".", "k8s/deployment.yaml"],
                                cwd=ROOT, capture_output=True, text=True, check=True)
        deployment = json.loads(source.stdout)
        script = "EXPR=" + run_block("Completar el Secret y el Deployment").split("EXPR=", 1)[1]
        script = script.replace('k8s/deployment.yaml', '-')
        for rollback, old in (("false", False), ("true", False), ("true", True)):
            with self.subTest(rollback=rollback, pre253=old), tempfile.TemporaryDirectory() as directory:
                fixture = json.loads(json.dumps(deployment))
                if old:
                    del fixture["spec"]["template"]["spec"]["initContainers"]
                    previous_app = fixture["spec"]["template"]["spec"]["containers"][0]
                    previous_app["env"] = [entry for entry in previous_app["env"]
                                           if entry["name"] != "SPRING_FLYWAY_ENABLED"]
                env = {"PATH": os.environ["PATH"], "IMAGE": "fake.invalid/identity",
                       "IMAGE_TAG": "a" * 40, "CONFIG_HASH": "fictitious-hash",
                       "IS_ROLLBACK": rollback, "RUNNER_TEMP": directory}
                subprocess.run(["bash", "-eu", "-o", "pipefail", "-c", script],
                               input=json.dumps(fixture), text=True, env=env, cwd=ROOT, check=True)
                rendered = subprocess.run(["yq", "-o=json"], text=True, capture_output=True,
                                          input=(Path(directory) / "deployment.yaml").read_text(), check=True)
                result = json.loads(rendered.stdout)
                pod = result["spec"]["template"]["spec"]
                self.assertNotIn("envFrom", pod)
                app = pod["containers"][0]
                self.assertNotIn("envFrom", app)
                self.assertEqual(app["image"], "fake.invalid/identity:" + "a" * 40)
                self.assertEqual(result["spec"]["template"]["metadata"]["annotations"]["checksum/config"],
                                 "fictitious-hash")
                app_env = {entry["name"]: entry for entry in app["env"]}
                if old:
                    self.assertNotIn("SPRING_FLYWAY_ENABLED", app_env)
                else:
                    self.assertEqual(app_env["SPRING_FLYWAY_ENABLED"]["value"], "false")
                self.assertFalse(any("MIGRATION" in key or key in ("SPRING_FLYWAY_USER", "SPRING_FLYWAY_PASSWORD")
                                     for key in app_env))

                self.assertEqual(secret_refs(app), {
                    "OTEL_ENABLED": ("identity-service-secret", "otel-enabled"),
                    "OTEL_EXPORTER_OTLP_ENDPOINT": ("identity-service-secret", "otel-endpoint"),
                    "OTEL_EXPORTER_OTLP_AUTHORIZATION": ("identity-service-secret", "otel-authorization"),
                    "INTERNAL_API_KEY": ("identity-service-secret", "internal-api-key"),
                    "FEEDBACK_SUPPORT_RECIPIENTS": ("identity-service-secret", "feedback-support-recipients"),
                    "BOOTSTRAP_SUPERADMIN_EMAIL": ("identity-service-secret", "bootstrap-superadmin-email"),
                    "BOOTSTRAP_SUPERADMIN_USERNAME": ("identity-service-secret", "bootstrap-superadmin-username"),
                    "BOOTSTRAP_SUPERADMIN_DISPLAY_NAME": ("identity-service-secret", "bootstrap-superadmin-display-name"),
                    "BOOTSTRAP_SUPERADMIN_PASSWORD": ("identity-service-secret", "bootstrap-superadmin-password"),
                    "DATABASE_URL": ("identity-service-secret", "database-url"),
                    "DB_USERNAME": ("identity-service-secret", "db-username"),
                    "DB_PASSWORD": ("identity-service-secret", "db-password"),
                    "JWT_SECRET": ("identity-service-secret", "jwt-secret"),
                    "MAIL_PASSWORD": ("identity-service-secret", "mail-password"),
                })

                for name in ("OTEL_ENABLED", "OTEL_EXPORTER_OTLP_ENDPOINT", "OTEL_EXPORTER_OTLP_AUTHORIZATION"):
                    self.assertTrue(app_env[name]["valueFrom"]["secretKeyRef"]["optional"])
                self.assertEqual(app_env["OTEL_TRACES_SAMPLER_ARG"]["value"], "1")
                self.assertEqual(app_env["OTEL_DEPLOYMENT_ENVIRONMENT"]["value"], "production")
                self.assertEqual(app_env["APP_VERSION"]["valueFrom"]["fieldRef"]["fieldPath"],
                                 "metadata.labels['app.kubernetes.io/version']")
                self.assertEqual(result["spec"]["template"]["metadata"]["labels"]["app.kubernetes.io/version"], "a" * 40)
                self.assertEqual(app["resources"], {"requests": {"cpu": "100m", "memory": "128Mi"},
                                                    "limits": {"cpu": "500m", "memory": "512Mi"}})
                self.assertEqual(len(pod["containers"]), 1)
                self.assertEqual(result["spec"]["replicas"], 1)

                if rollback == "true":
                    self.assertNotIn("initContainers", pod)
                else:
                    migrate = pod["initContainers"][0]
                    self.assertNotIn("envFrom", migrate)
                    self.assertEqual(migrate["name"], "migrate")
                    self.assertEqual(migrate["image"], app["image"])
                    self.assertEqual(
                        migrate["command"],
                        [
                            "java",
                            "-Dloader.main=com.udesax.identity_migration.MigrationApplication",
                            "-cp",
                            "/app/app.jar",
                            "org.springframework.boot.loader.launch.PropertiesLauncher",
                        ],
                    )
                    self.assertEqual({entry["name"] for entry in migrate["env"]},
                                     {"SPRING_FLYWAY_URL", "SPRING_FLYWAY_USER", "SPRING_FLYWAY_PASSWORD"})
                    self.assertEqual(secret_refs(migrate), {
                        "SPRING_FLYWAY_URL": ("identity-service-secret", "database-url"),
                        "SPRING_FLYWAY_USER": ("identity-service-secret", "db-migration-username"),
                        "SPRING_FLYWAY_PASSWORD": ("identity-service-secret", "db-migration-password"),
                    })

    def test_otel_workflow_variables(self):
        env = step_env("Completar el Secret y el Deployment")
        self.assertEqual(env["OTEL_ENABLED"], "${{ vars.OTEL_ENABLED || 'false' }}")
        self.assertEqual(env["GRAFANA_OTLP_ENDPOINT"], "${{ secrets.GRAFANA_OTLP_ENDPOINT }}")
        self.assertEqual(env["GRAFANA_OTLP_AUTHORIZATION"], "${{ secrets.GRAFANA_OTLP_AUTHORIZATION }}")

    def test_validacion_antes_de_render_y_apply(self):
        workflow = WORKFLOW.read_text()
        self.assertLess(workflow.index("- name: Validar credenciales de base"),
                        workflow.index("- name: Completar el Secret y el Deployment"))
        self.assertLess(workflow.index("- name: Validar credenciales de base"),
                        workflow.index("- name: Aplicar manifests"))

        step_header = []
        for line in step_lines("Validar credenciales de base"):
            if line.startswith("        run:"):
                break
            step_header.append(line.strip())
        self.assertFalse(
            any(line.startswith("if:") for line in step_header),
            "El paso 'Validar credenciales de base' no debe tener cláusula if: a nivel step",
        )
        self.assertFalse(
            any(line.startswith("continue-on-error:") for line in step_header),
            "El paso 'Validar credenciales de base' no debe tener continue-on-error:",
        )


if __name__ == "__main__":
    unittest.main()
