"""Run identical CLI and SQL checks against disposable H2 databases."""
import os
from pathlib import Path
import re
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / "out"
DRIVER = Path(os.environ.get("H2_JAR", OUT / "h2-2.3.232.jar")).resolve()
JAVA = "java"
JAVAC = "javac"


def run(*args, env=None):
    return subprocess.run(
        args, cwd=ROOT, env=env, encoding="utf-8", errors="replace",
        stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=30
    )


class JdbcWorkflow(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        if not DRIVER.is_file():
            raise FileNotFoundError(DRIVER)
        cls.build = tempfile.TemporaryDirectory()
        cls.addClassCleanup(cls.build.cleanup)
        compiled = run(JAVAC, "--release", "21", "-encoding", "UTF-8", "-d", cls.build.name,
                       *map(str, sorted((ROOT / "src/java").glob("*.java"))))
        if compiled.returncode:
            raise RuntimeError(compiled.stdout)
        cls.classpath = os.pathsep.join((cls.build.name, str(DRIVER)))

    def setUp(self):
        OUT.mkdir(exist_ok=True)
        sandbox = tempfile.TemporaryDirectory(dir=OUT)
        self.addCleanup(sandbox.cleanup)
        self.directory = Path(sandbox.name)
        self.url = "jdbc:h2:file:" + (self.directory / "sewing").as_posix()
        self.env = dict(os.environ, SEWING_DB_URL=self.url + ";IFEXISTS=TRUE",
                        SEWING_DB_USER="sa", SEWING_DB_PASSWORD="")
        self.script(ROOT / "db/schema.sql")
        self.script(ROOT / "db/seed.sql")

    def script(self, path, expected=0):
        result = run(JAVA, "-Dfile.encoding=UTF-8", "-cp", str(DRIVER), "org.h2.tools.RunScript",
                     "-url", self.url, "-user", "sa", "-script", str(path), "-showResults")
        if expected == 0:
            self.assertEqual(result.returncode, 0, result.stdout)
        else:
            self.assertNotEqual(result.returncode, 0, result.stdout)
        return result.stdout

    def sql(self, sql, expected=0):
        query = self.directory / "check.sql"
        query.write_text(sql, encoding="utf-8")
        return self.script(query, expected)

    def cli(self, order, code):
        result = run(JAVA, "-cp", self.classpath, "Main", "--db", str(order), env=self.env)
        self.assertEqual(result.returncode, code, result.stdout)
        return result.stdout

    def tasks(self, expected):
        out = self.sql("SELECT COUNT(*) FROM production_tasks;")
        self.assertEqual(re.findall(r"^--> (\d+)\s*$", out, re.MULTILINE), [str(expected)], out)

    def test_t01_complete_stock_and_cost(self):
        out = self.cli(1001, 0)
        for marker in ("Комплектность: ОК", "Материалы: ОК", "8 850,00 руб.",
                       "7 900,00 руб.", "ИТОГО: 16 750,00 руб.", "№ 1 сохранено в БД"):
            self.assertIn(marker, out)
        persisted = self.sql("SELECT order_id, task_id, due_date FROM production_tasks;")
        self.assertIn("--> 1001 1 2099-12-15", persisted)
        crosscheck = self.script(ROOT / "db/queries.sql")
        self.assertRegex(crosscheck, r"--> 1001 885000\.0+ 790000\.0+ 1675000\.0+")

    def test_t02_empty_order(self):
        out = self.cli(1002, 1)
        for marker in ("срок готовности", "мерка: обхват груди", "перечень материалов",
                       "перечень работ", "ИТОГО: 0,00 руб."):
            self.assertIn(marker, out)
        self.tasks(0)

    def test_t03_aggregate_shortage(self):
        out = self.cli(1003, 1)
        self.assertIn("требуется 13.000, в наличии 12.000", out)
        self.assertIn("Не хватает материалов", out)
        self.tasks(0)

    def test_t04_exact_stock_and_due_today(self):
        self.sql("UPDATE order_materials SET quantity=9 WHERE order_material_id=5;"
                 "UPDATE orders SET due_date=CURRENT_DATE WHERE order_id=1003;")
        out = self.cli(1003, 0)
        self.assertIn("Материалы: ОК", out)
        self.assertIn("ИТОГО: 29 800,00 руб.", out)
        persisted = self.sql("SELECT issued_at = due_date FROM production_tasks;")
        self.assertIn("--> TRUE", persisted)

    def test_t05_past_due(self):
        self.sql("UPDATE orders SET due_date=DATE '2000-01-01' WHERE order_id=1001;")
        self.assertIn("Истёк срок готовности", self.cli(1001, 1))
        self.tasks(0)

    def test_t06_not_approved(self):
        self.sql("UPDATE orders SET status='черновик' WHERE order_id=1001;")
        self.assertIn("Заказ не согласован", self.cli(1001, 1))
        self.tasks(0)

    def test_t07_process_restart_and_retry(self):
        original = self.cli(1001, 0)
        again = self.cli(1001, 0)
        self.assertEqual(original, again)
        self.assertIn("№ 1 сохранено в БД", again)
        self.tasks(1)

    def test_t08_unknown_order_and_invalid_id(self):
        self.assertIn("Заказ не найден", self.cli(9999, 1))
        self.assertIn("Ошибка ввода", self.cli("abc", 2))
        self.tasks(0)

    def test_t09_sql_constraints(self):
        fk = self.sql("UPDATE orders SET customer_id=9999 WHERE order_id=1001;", 1)
        self.assertIn("[23506-", fk)
        check = self.sql("UPDATE order_materials SET quantity=0 WHERE order_material_id=1;", 1)
        self.assertIn("[23513-", check)
        self.tasks(0)

    def test_t10_failed_write_can_be_retried(self):
        self.sql("ALTER TABLE production_tasks ADD CONSTRAINT test_reject CHECK (order_id <> 1001);")
        self.assertIn("SQLState 23513", self.cli(1001, 2))
        self.tasks(0)
        self.sql("ALTER TABLE production_tasks DROP CONSTRAINT test_reject;")
        self.assertIn("сохранено в БД", self.cli(1001, 0))
        self.tasks(1)

    def test_t11_whitespace_requirements(self):
        self.sql("UPDATE orders SET requirements='   ' WHERE order_id=1001;")
        self.assertIn("пожелания и требования", self.cli(1001, 1))
        self.tasks(0)

    def test_t12_fractional_cost_uses_the_order_price(self):
        self.sql("UPDATE order_materials SET quantity=2.875, unit_price_kopecks=230001 "
                 "WHERE order_material_id=1;")
        self.assertIn("ИТОГО: 16 462,53 руб.", self.cli(1001, 0))
        self.tasks(1)


if __name__ == "__main__":
    unittest.main(verbosity=2)
