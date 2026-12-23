"""Exercise the actual SQLite schema statements from OfflineLibrary on SQLite."""
import re
import sqlite3
import unittest
from pathlib import Path

SOURCE = (Path(__file__).resolve().parents[1] / "app/src/main/java/com/cookiejarapps/android/"
          "smartcookieweb/offline/OfflineLibrary.kt").read_text()

def sqls(method):
    body = SOURCE.split("fun " + method + "(", 1)[1].split("\n    }", 1)[0]
    return ["".join(re.findall(r'"([^"]*)"', expression))
            for expression in re.findall(r'db\.execSQL\(((?:"[^"]*"\s*\+?\s*)+)\)', body, re.S)]

class OfflinePackSchemaTest(unittest.TestCase):
    def setUp(self):
        self.db = sqlite3.connect(":memory:")
        self.db.execute("PRAGMA foreign_keys=ON")
        # Version 2 schema and existing reading progress.
        self.db.execute(sqls("onCreate")[0])
        self.db.execute("INSERT INTO article VALUES(1,'https://docs.test/a','A','body',10,4,3500)")
        for statement in sqls("createPackTables"):
            self.db.execute(statement)
        self.db.execute("INSERT INTO offline_pack VALUES(1,'Manual','https://docs.test/','https://docs.test',10,10)")
        self.db.execute("INSERT INTO offline_pack_page VALUES(1,1,'https://docs.test/a',10)")
        for statement in sqls("createVisitTable"):
            self.db.execute(statement)

    def tearDown(self):
        self.db.close()

    def test_migration_preserves_existing_articles_and_reading_progress(self):
        self.assertEqual(self.db.execute("SELECT title,html,reading_position FROM article").fetchone(),
                         ("A","body",3500))

    def test_canonical_membership_uniqueness(self):
        self.db.execute("INSERT INTO article VALUES(2,'https://docs.test/a#anchor','A2','body',11,4,0)")
        with self.assertRaises(sqlite3.IntegrityError):
            self.db.execute("INSERT INTO offline_pack_page VALUES(1,2,'https://docs.test/a',11)")
        with self.assertRaises(sqlite3.IntegrityError):
            self.db.execute("INSERT INTO offline_pack_page VALUES(1,1,'https://docs.test/other',11)")

    def test_remove_pack_preserves_saved_copy(self):
        self.db.execute("DELETE FROM offline_pack WHERE id=1")
        self.assertEqual(self.db.execute("SELECT COUNT(*) FROM offline_pack_page").fetchone()[0], 0)
        self.assertEqual(self.db.execute("SELECT COUNT(*) FROM article").fetchone()[0], 1)

    def test_delete_article_clears_membership(self):
        self.db.execute("DELETE FROM article WHERE id=1")
        self.assertEqual(self.db.execute("SELECT COUNT(*) FROM offline_pack_page").fetchone()[0], 0)
        self.assertEqual(self.db.execute("SELECT COUNT(*) FROM offline_pack").fetchone()[0], 1)

    def test_history_is_deduplicated_by_pack_and_page(self):
        self.db.execute("INSERT OR REPLACE INTO offline_visit(pack_id,article_id,visited) VALUES(1,1,12)")
        self.db.execute("INSERT OR REPLACE INTO offline_visit(pack_id,article_id,visited) VALUES(1,1,20)")
        self.db.execute("INSERT OR REPLACE INTO offline_visit(pack_id,article_id,visited) VALUES(NULL,1,13)")
        self.assertEqual(self.db.execute("SELECT pack_id,visited FROM offline_visit ORDER BY visited").fetchall(), [(None,13),(1,20)])

    def test_history_removal_cascades_without_removing_articles(self):
        self.db.execute("INSERT INTO offline_visit(pack_id,article_id,visited) VALUES(1,1,12)")
        self.db.execute("INSERT INTO offline_visit(pack_id,article_id,visited) VALUES(NULL,1,13)")
        self.db.execute("DELETE FROM offline_pack WHERE id=1")
        self.assertEqual(self.db.execute("SELECT pack_id FROM offline_visit").fetchall(), [(None,)])
        self.db.execute("DELETE FROM article WHERE id=1")
        self.assertEqual(self.db.execute("SELECT COUNT(*) FROM offline_visit").fetchone()[0],0)

if __name__ == "__main__":
    unittest.main()
