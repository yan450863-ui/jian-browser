import tempfile
import unittest
from pathlib import Path
from zipfile import ZIP_DEFLATED, ZIP_STORED, ZipFile

from apk_size_audit import compare, inspect


class SizeAuditTest(unittest.TestCase):
    def test_groups_abis_and_comparison(self):
        with tempfile.TemporaryDirectory() as folder:
            before = Path(folder, "before.apk")
            after = Path(folder, "after.apk")
            for path, dex in [(before, b"x" * 200), (after, b"x" * 20)]:
                with ZipFile(path, "w") as z:
                    z.writestr("classes.dex", dex, compress_type=ZIP_STORED)
                    z.writestr("classes2.dex", b"x", compress_type=ZIP_STORED)
                    z.writestr("resources.arsc", b"abc", compress_type=ZIP_STORED)
                    z.writestr("lib/arm64-v8a/libavcodec.so", b"y"*150, compress_type=ZIP_DEFLATED)
                    z.writestr("lib/arm64-v8a/libxul.so", b"z"*33, compress_type=ZIP_STORED)
                    z.writestr("assets/omni.ja", b"zip", compress_type=ZIP_STORED)
                    z.writestr("empty/", b"")
            a, b = inspect(before), inspect(after)
            self.assertEqual(a["archive_groups"]["dex"]["uncompressed_bytes"], 201)
            self.assertEqual(a["archive_groups"]["resource_table"]["compressed_bytes"], 3)
            self.assertEqual(a["native_abis"]["arm64-v8a"]["entries"], 2)
            self.assertEqual(a["native_uncompressed_entries"]["uncompressed_bytes"], 33)
            self.assertEqual(a["ffmpeg_named_native_entries"]["uncompressed_bytes"], 150)
            self.assertEqual(len(a["sha256"]), 64)
            self.assertEqual(compare(a, b)["apk_bytes_delta"], -180)
            self.assertEqual(compare(a, b)["compressed_bytes_delta_by_group"]["dex"], -180)

    def test_missing_group_compares_as_zero(self):
        a = {"apk_bytes": 3, "archive_groups": {"dex": {"compressed_bytes": 3}}}
        b = {"apk_bytes": 0, "archive_groups": {}}
        self.assertEqual(compare(a, b)["compressed_bytes_delta_by_group"]["dex"], -3)


if __name__ == "__main__":
    unittest.main()
