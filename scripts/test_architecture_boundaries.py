import importlib.util
from pathlib import Path
import tempfile
import unittest

SCRIPT = Path(__file__).with_name("verify_architecture_boundaries.py")
SPEC = importlib.util.spec_from_file_location("architecture_guard", SCRIPT)
GUARD = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(GUARD)

class ArchitectureBoundaryTest(unittest.TestCase):
    def test_rejects_vendor_import_in_core(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            source = root / "ekam-core/src/main/kotlin/Sample.kt"
            source.parent.mkdir(parents=True)
            source.write_text("import com.google.firebase.analytics.FirebaseAnalytics\n")
            self.assertEqual(1, len(GUARD.violations(root)))

    def test_accepts_vendor_free_core(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            source = root / "ekam-core/src/main/kotlin/Sample.kt"
            source.parent.mkdir(parents=True)
            source.write_text("import kotlin.collections.List\n")
            self.assertEqual([], GUARD.violations(root))

if __name__ == "__main__":
    unittest.main()
