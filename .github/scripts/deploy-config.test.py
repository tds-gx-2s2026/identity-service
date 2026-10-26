#!/usr/bin/env python3
"""Prueba los bloques reales del workflow con credenciales ficticias, sin AWS."""
import json
import os
import shutil
import tempfile
from pathlib import Path
import subprocess
import unittest

ROOT = Path(__file__).resolve().parents[2]
WORKFLOW = ROOT / ".github/workflows/deploy.yml"


def run_block(name):
    lines = WORKFLOW.read_text().splitlines()
    start = lines.index("      - name: " + name)
    block = []
    collecting = False
    for line in lines[start + 1:]:
        if line.startswith("      - name:"):
            break
        if line == "        run: |":
            collecting = True
        elif collecting:
            block.append(line[10:])
    return "\n".join(block)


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

    @unittest.skipUnless(shutil.which("yq"), "yq no está instalado")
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
                app = pod["containers"][0]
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
                if rollback == "true":
                    self.assertNotIn("initContainers", pod)
                else:
                    migrate = pod["initContainers"][0]
                    self.assertEqual(migrate["name"], "migrate")
                    self.assertEqual(migrate["image"], app["image"])
                    self.assertIn("-Dloader.main=com.udesax.identity_migration.MigrationApplication", migrate["command"])
                    self.assertEqual({entry["name"] for entry in migrate["env"]},
                                     {"SPRING_FLYWAY_URL", "SPRING_FLYWAY_USER", "SPRING_FLYWAY_PASSWORD"})
                    self.assertEqual({entry["valueFrom"]["secretKeyRef"]["key"] for entry in migrate["env"]},
                                     {"database-url", "db-migration-username", "db-migration-password"})

    def test_validacion_antes_de_render_y_apply(self):
        workflow = WORKFLOW.read_text()
        self.assertLess(workflow.index("- name: Validar credenciales de base"),
                        workflow.index("- name: Completar el Secret"))
        self.assertLess(workflow.index("- name: Validar credenciales de base"),
                        workflow.index("- name: Aplicar manifests"))


if __name__ == "__main__":
    unittest.main()
