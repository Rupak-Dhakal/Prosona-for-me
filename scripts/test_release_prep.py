#!/usr/bin/env python3
"""Tests for release_prep.py, each in a throwaway git repository (nothing in this checkout is changed).

Run from the repository root (Python 3, git):

    python3 scripts/test_release_prep.py
"""

from __future__ import annotations

import contextlib
import io
import os
import shutil
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

sys.dont_write_bytecode = True  # leave no scripts/__pycache__ behind
sys.path.insert(0, str(Path(__file__).resolve().parent))
import release_prep as rp  # noqa: E402

ROOT = Path(__file__).resolve().parent.parent
LIMIT = rp.CHANGELOG_MAX_CHARS
APK = {
    "APK_NAME": "Prosona-v1.7.0-arm64-v8a.apk",
    "APK_ABI_LABEL": "`arm64-v8a`",
    "APK_MIN_ANDROID": "8.0",
    "APK_SHA256": "ab" * 32,
}


def run(*args: str, cwd: Path) -> str:
    return subprocess.run(args, cwd=cwd, check=True, capture_output=True, text=True).stdout


class RepoTest(unittest.TestCase):
    """A repository shaped like Prosona at v1.6.2 (versionCode 15), plus commits made by each test."""

    def setUp(self) -> None:
        self.tmp = Path(tempfile.mkdtemp(prefix="release-prep-"))
        self.addCleanup(shutil.rmtree, self.tmp, ignore_errors=True)
        self.old_cwd = os.getcwd()
        os.chdir(self.tmp)
        self.addCleanup(os.chdir, self.old_cwd)
        for key in ("GITHUB_ACTIONS", "GITHUB_OUTPUT", "GITHUB_SERVER_URL", "GITHUB_REPOSITORY"):
            os.environ.pop(key, None)
        run("git", "init", "-q", "-b", "main", cwd=self.tmp)
        run("git", "config", "user.name", "Test", cwd=self.tmp)
        run("git", "config", "user.email", "test@example.invalid", cwd=self.tmp)
        run("git", "config", "commit.gpgsign", "false", cwd=self.tmp)
        run("git", "config", "tag.gpgsign", "false", cwd=self.tmp)
        (self.tmp / "app").mkdir()
        gradle = (ROOT / "app/build.gradle.kts").read_text(encoding="utf-8")
        code, name = rp.read_versions(gradle)
        self.gradle = rp.bump_gradle(gradle, 15, "1.6.2")  # pin the fixture to v1.6.2, whatever main says now
        Path("app/build.gradle.kts").write_text(self.gradle, encoding="utf-8")
        for locale in rp.LOCALES:
            path = rp.changelog_path(locale, 15)
            path.parent.mkdir(parents=True)
            shutil.copy(ROOT / path, path)
        Path("docs/releases").mkdir(parents=True)
        shutil.copy(ROOT / "docs/releases/v1.6.2.md", "docs/releases/v1.6.2.md")
        self.commit("chore(release): prepare v1.6.2")
        run("git", "tag", "-a", "v1.6.2", "-m", "Prosona v1.6.2", cwd=self.tmp)

    def commit(self, subject: str) -> None:
        run("git", "add", "-A", cwd=self.tmp)
        run("git", "commit", "-q", "--allow-empty", "-m", subject, cwd=self.tmp)

    def history(self) -> None:
        for subject in (
            "feat(sync): sync reading places across devices via a backup folder",
            "chore(ci): cache gradle",
            "fix(player): resume at the right sentence after a call (#31)",
            "docs: explain the release flow",
            "Update release.yml",
            "Merge branch 'feat/x' into main",
            "perf(pdf): parse large PDFs twice as fast",
            "feat(sync): sync reading places across devices via a backup folder",  # duplicate subject
            "Polish the library grid spacing",
            "refactor(core): split TextPipeline",
            "fixup! feat(sync): something",
        ):
            self.commit(subject)

    def prepare(self, version: str = "1.7.0", theme: str = "", en: str = "", tr: str = "") -> dict[str, str]:
        with contextlib.redirect_stdout(io.StringIO()):
            return rp.prepare(version, theme, en, tr)

    def changelog(self, locale: str, code: int = 16) -> str:
        return rp.changelog_path(locale, code).read_text(encoding="utf-8")

    def assert_store_ready(self, code: int = 16) -> None:
        for locale in rp.LOCALES:
            text = self.changelog(locale, code)
            self.assertTrue(text.strip(), locale)
            self.assertLessEqual(len(text), LIMIT, locale)
            self.assertTrue(text.endswith("\n") and "\n" not in text[:-1], f"{locale}: one line + newline")


class VersionTest(RepoTest):
    def test_normalize_accepts_plain_and_v_prefixed(self) -> None:
        for raw in ("1.7.0", "v1.7.0", " V1.7.0 ", "10.0.12"):
            self.assertEqual(rp.normalize_version(raw), raw.strip().lstrip("vV"))

    def test_normalize_rejects_non_semver(self) -> None:
        for raw in ("", "1.7", "1.7.0.1", "1.7.0-rc1", "01.7.0", "1.07.0", "v", "1.7.0;rm", "latest"):
            with self.assertRaises(rp.ReleaseError, msg=raw):
                rp.normalize_version(raw)

    def test_semver_guard_refuses_same_or_lower(self) -> None:
        for version in ("1.6.2", "1.6.1", "1.5.9", "0.9.0"):
            with self.assertRaises(rp.ReleaseError, msg=version):
                self.prepare(version)
        self.assertEqual(Path("app/build.gradle.kts").read_text(encoding="utf-8"), self.gradle, "nothing written")
        self.assertFalse(rp.changelog_path("en-US", 16).exists())

    def test_semver_guard_compares_numerically(self) -> None:
        Path("app/build.gradle.kts").write_text(rp.bump_gradle(self.gradle, 15, "1.9.0"), encoding="utf-8")
        self.assertEqual(self.prepare("1.10.0")["next_version_code"], "16")

    def test_bump_changes_only_the_two_version_lines(self) -> None:
        out = self.prepare("v1.7.0")
        self.assertEqual((out["release_tag"], out["version_name"], out["next_version_code"]), ("v1.7.0", "1.7.0", "16"))
        new = Path("app/build.gradle.kts").read_text(encoding="utf-8")
        self.assertEqual(rp.read_versions(new), (16, "1.7.0"))
        changed = [(a, b) for a, b in zip(self.gradle.splitlines(), new.splitlines()) if a != b]
        self.assertEqual(len(changed), 2)
        self.assertEqual(len(self.gradle.splitlines()), len(new.splitlines()))
        self.assertIn('versionName = "1.7.0"', new)
        self.assertIn("versionCode = 16", new)

    def test_prepare_does_not_commit(self) -> None:
        head = run("git", "rev-parse", "HEAD", cwd=self.tmp)
        self.prepare()
        self.assertEqual(run("git", "rev-parse", "HEAD", cwd=self.tmp), head)


class BlankInputTest(RepoTest):
    """Pure one-click: no doc, no inputs. Notes come from the commits since v1.6.2."""

    def test_changelogs_from_commits(self) -> None:
        self.history()
        os.environ.update(GITHUB_SERVER_URL="https://github.com", GITHUB_REPOSITORY="order-afk/Prosona")
        self.addCleanup(os.environ.pop, "GITHUB_SERVER_URL")
        self.addCleanup(os.environ.pop, "GITHUB_REPOSITORY")
        out = self.prepare()
        self.assertEqual(out["previous_tag"], "v1.6.2")
        self.assert_store_ready()
        en, tr = self.changelog("en-US"), self.changelog("tr-TR")
        self.assertEqual(
            en.strip(),
            "Sync reading places across devices via a backup folder. Resume at the right sentence after a call. "
            "Parse large PDFs twice as fast. Polish the library grid spacing.",
        )
        self.assertTrue(tr.startswith("Bu sürümdeki değişiklikler: Sync reading places"))
        for noise in ("cache gradle", "release flow", "Update release.yml", "Merge", "TextPipeline", "fixup", "#31"):
            self.assertNotIn(noise, en)

        self.assertEqual(out["doc_created"], "true")
        doc = Path("docs/releases/v1.7.0.md").read_text(encoding="utf-8")
        parsed = rp.parse_doc(doc, "v1.7.0", "doc")
        self.assertEqual(parsed.title, "v1.7.0 — Prosona")
        self.assertIn("### What's New in v1.7.0", doc)
        self.assertIn("#### New\n\n* Sync reading places across devices via a backup folder\n", doc)
        self.assertIn("#### Fixed\n\n* Resume at the right sentence after a call (#31)\n", doc)
        self.assertIn("#### Faster\n\n* Parse large PDFs twice as fast\n", doc)
        self.assertIn("#### Other\n\n* Polish the library grid spacing\n", doc)
        self.assertIn("https://github.com/order-afk/Prosona/compare/v1.6.2...v1.7.0", doc)
        self.assertNotIn("Yenilikleri", doc)

    def test_only_internal_commits_give_a_maintenance_note(self) -> None:
        self.commit("chore(deps): bump agp")
        self.commit("ci: tweak cache")
        self.prepare()
        self.assert_store_ready()
        self.assertEqual(self.changelog("en-US").strip(), rp.MAINTENANCE["en-US"])
        self.assertEqual(self.changelog("tr-TR").strip(), rp.MAINTENANCE["tr-TR"])
        self.assertIn(rp.MAINTENANCE["en-US"], Path("docs/releases/v1.7.0.md").read_text(encoding="utf-8"))

    def test_many_commits_are_cut_to_the_store_limit(self) -> None:
        for i in range(60):
            self.commit(f"feat(area{i}): add a reasonably descriptive user-facing improvement number {i}")
        self.prepare()
        self.assert_store_ready()
        self.assertTrue(self.changelog("en-US").rstrip().endswith("And more."))
        self.assertTrue(self.changelog("tr-TR").rstrip().endswith("Ve daha fazlası."))
        doc = Path("docs/releases/v1.7.0.md").read_text(encoding="utf-8")
        self.assertIn("improvement number 59", doc, "the GitHub notes keep every commit")

    def test_html_in_subjects_is_escaped_in_the_doc(self) -> None:
        self.commit("fix(epub): keep paragraphs after an unclosed <br> tag")
        self.prepare()
        self.assertIn("unclosed &lt;br&gt; tag", Path("docs/releases/v1.7.0.md").read_text(encoding="utf-8"))
        self.assertIn("unclosed <br> tag.", self.changelog("en-US"))


class InputNotesTest(RepoTest):
    def test_theme_and_bilingual_notes(self) -> None:
        self.history()
        out = self.prepare(
            theme="  Listen,  Sync & Read ",
            en="- Sync your reading place across devices\\n- **Sleep timer** that fades out",
            tr="Okuma yeriniz cihazlar arasında eşitlenir.\\nYavaşça kısılan uyku zamanlayıcısı",
        )
        self.assert_store_ready()
        self.assertEqual(
            self.changelog("en-US").strip(), "Sync your reading place across devices. Sleep timer that fades out."
        )
        self.assertEqual(
            self.changelog("tr-TR").strip(),
            "Okuma yeriniz cihazlar arasında eşitlenir. Yavaşça kısılan uyku zamanlayıcısı.",
        )
        doc = Path("docs/releases/v1.7.0.md").read_text(encoding="utf-8")
        self.assertEqual(out["doc_created"], "true")
        self.assertTrue(doc.startswith("# v1.7.0 — Prosona: Listen, Sync & Read\n"))
        self.assertIn("### What's New in v1.7.0\n\n- Sync your reading place across devices\n- **Sleep timer**", doc)
        self.assertIn("\n---\n\n### v1.7.0 Yenilikleri\n\nOkuma yeriniz", doc)
        self.assertNotIn("compare/", doc)

    def test_invalid_generated_doc_writes_nothing(self) -> None:
        with self.assertRaises(rp.ReleaseError):
            self.prepare(en="Copied from vX.Y.Z of the template")
        self.assertFalse(rp.changelog_path("en-US", 16).exists())
        self.assertFalse(Path("docs/releases/v1.7.0.md").exists())
        self.assertEqual(Path("app/build.gradle.kts").read_text(encoding="utf-8"), self.gradle)

    def test_tr_falls_back_to_en_input(self) -> None:
        self.prepare(en="Faster startup")
        self.assertEqual(self.changelog("en-US"), "Faster startup.\n")
        self.assertEqual(self.changelog("tr-TR"), "Faster startup.\n")
        self.assertNotIn("Yenilikleri", Path("docs/releases/v1.7.0.md").read_text(encoding="utf-8"))

    def test_tr_only_input_keeps_en_from_commits(self) -> None:
        self.history()
        self.prepare(tr="Daha hızlı açılış")
        self.assertTrue(self.changelog("en-US").startswith("Sync reading places across devices"))
        self.assertEqual(self.changelog("tr-TR"), "Daha hızlı açılış.\n")
        doc = Path("docs/releases/v1.7.0.md").read_text(encoding="utf-8")
        self.assertIn("* Sync reading places", doc)
        self.assertIn("### v1.7.0 Yenilikleri\n\nDaha hızlı açılış", doc)

    def test_long_input_is_cut_at_a_word_boundary(self) -> None:
        words = " ".join(f"şğüıöç{i}" for i in range(400))  # multi-byte letters: the limit counts characters
        self.prepare(en=words, tr=words)
        self.assert_store_ready()
        for locale in rp.LOCALES:
            text = self.changelog(locale).rstrip("\n")
            self.assertTrue(text.endswith("…"), locale)
            self.assertGreater(len(text.encode("utf-8")), LIMIT, "bytes may exceed the limit, characters may not")
            self.assertIn(text[:-1].rsplit(" ", 1)[-1], words.split(" "), "no word is cut in half")

    def test_many_input_lines_drop_whole_sentences(self) -> None:
        lines = "\\n".join(f"- Highlight number {i} with a few more words to make it long" for i in range(30))
        self.prepare(en=lines)
        self.assert_store_ready()
        en = self.changelog("en-US").strip()
        self.assertTrue(en.endswith(". And more."))
        self.assertNotIn("…", en)


class DocPriorityTest(RepoTest):
    def write_doc(self) -> str:
        doc = (ROOT / "docs/releases/v1.6.2.md").read_text(encoding="utf-8").replace("v1.6.2", "v1.7.0")
        Path("docs/releases/v1.7.0.md").write_text(doc, encoding="utf-8")
        self.commit("docs(release): v1.7.0 notes")
        return doc

    def test_existing_doc_wins_over_inputs_and_is_not_modified(self) -> None:
        doc = self.write_doc()
        self.history()
        out = self.prepare(theme="Ignored For The Doc", en="ignored", tr="yok sayılır")
        self.assertEqual(out["doc_created"], "false")
        self.assertEqual(Path("docs/releases/v1.7.0.md").read_text(encoding="utf-8"), doc)
        self.assert_store_ready()
        en, tr = self.changelog("en-US"), self.changelog("tr-TR")
        self.assertTrue(en.startswith("Cleaner EPUB 2/3 Text Extraction: Malformed Markup Recovery, Footnote"))
        self.assertIn("Seamless Upgrade & Backup Compatibility: Automatic Remapping on Open", en)
        self.assertTrue(tr.startswith("Daha Temiz EPUB 2/3 Metin Çıkarımı: Bozuk İşaretleme Onarımı"))
        self.assertNotIn("ignored", en)

    def test_doc_without_tr_section_uses_en_for_tr(self) -> None:
        Path("docs/releases/v1.7.0.md").write_text(
            "# v1.7.0 — Prosona: Small\n\n### What's New in v1.7.0\n\n* Fixes a crash when opening some PDFs. More.\n",
            encoding="utf-8",
        )
        self.prepare()
        self.assertEqual(self.changelog("en-US"), "Fixes a crash when opening some PDFs.\n")
        self.assertEqual(self.changelog("tr-TR"), "Fixes a crash when opening some PDFs.\n")

    def test_template_doc_is_refused(self) -> None:
        shutil.copy(ROOT / "docs/releases/_TEMPLATE.md", "docs/releases/v1.7.0.md")
        with self.assertRaises(rp.ReleaseError):
            self.prepare()

    def test_existing_changelog_is_kept_and_checked(self) -> None:
        path = rp.changelog_path("en-US", 16)
        path.write_text("Hand-written notes.\n", encoding="utf-8")
        self.prepare(en="From the input")
        self.assertEqual(self.changelog("en-US"), "Hand-written notes.\n")
        self.assertEqual(self.changelog("tr-TR"), "From the input.\n")

    def test_existing_changelog_over_the_limit_is_refused(self) -> None:
        rp.changelog_path("tr-TR", 16).write_text("ş" * LIMIT + "\n", encoding="utf-8")
        with self.assertRaises(rp.ReleaseError):
            self.prepare(en="x")


class NotesTest(RepoTest):
    def notes(self, tag: str = "v1.7.0", code: str = "16", theme: str = "", apk: dict | None = None) -> tuple[str, str]:
        out = self.tmp / "out"
        with contextlib.redirect_stdout(io.StringIO()):
            rp.notes(tag, code, theme, APK if apk is None else apk, out, allow_origin_main=False)
        return (out / "release-title.txt").read_text(encoding="utf-8"), (out / "release-notes.md").read_text("utf-8")

    def test_notes_from_doc_with_footer(self) -> None:
        title, body = self.notes("v1.6.2", "15")
        self.assertEqual(
            title,
            "v1.6.2 — Prosona: Cleaner EPUB & PDF Extraction, Multi-Column Layout Engine & Seamless Remapping",
        )
        self.assertTrue(body.startswith("### What's New in v1.6.2\n\n#### Cleaner EPUB 2/3 Text Extraction\n"))
        self.assertIn("\n### v1.6.2 Yenilikleri\n", body)
        self.assertIn("\n---\n\n#### Privacy & Build Verification\n", body)
        self.assertIn("* **APK:** `Prosona-v1.7.0-arm64-v8a.apk` (`arm64-v8a`, Android 8.0+, 16 KB aligned)\n", body)
        self.assertIn(f"* **SHA-256:** `{'ab' * 32}` (also attached as `Prosona-v1.7.0-arm64-v8a.apk.sha256`;", body)
        self.assertIn("zero `INTERNET` or broad storage permissions", body)
        self.assertIn("* **İmza:** GitHub ve F-Droid", body)

    def test_theme_renames_the_title(self) -> None:
        title, _ = self.notes("v1.6.2", "15", theme=" Listen,  Sync & Read ")
        self.assertEqual(title, "v1.6.2 — Prosona: Listen, Sync & Read")

    def test_generated_doc_round_trips(self) -> None:
        self.history()
        self.prepare(theme="Listen, Sync & Read")
        title, body = self.notes()
        self.assertEqual(title, "v1.7.0 — Prosona: Listen, Sync & Read")
        self.assertTrue(body.startswith("### What's New in v1.7.0\n\n#### New\n\n* Sync reading places"))
        self.assertEqual(body.count("#### Privacy & Build Verification"), 1)

    def test_fastlane_fallback_without_doc(self) -> None:
        Path("docs/releases/v1.6.2.md").unlink()
        title, body = self.notes("v1.6.2", "15")
        self.assertEqual(title, "v1.6.2 — Prosona")
        self.assertTrue(body.startswith("### What's New in v1.6.2\n\nCleaner EPUB text:"))
        self.assertIn("\n---\n\n### v1.6.2 Yenilikleri\n\nDaha temiz EPUB metni:", body)

    def test_no_doc_and_no_changelog_fails(self) -> None:
        with self.assertRaises(rp.ReleaseError):
            self.notes("v9.9.9", "99")

    def test_missing_apk_details_fail(self) -> None:
        with self.assertRaises(rp.ReleaseError):
            self.notes("v1.6.2", "15", apk={**APK, "APK_SHA256": ""})

    def test_comments_are_dropped_and_title_must_match(self) -> None:
        Path("docs/releases/v1.7.0.md").write_text(
            "<!-- guidance\n  spanning lines -->\n# v1.7.0 — Prosona\n\n\nBody line\n"
            "<!-- hidden -->\nAfter\n",
            encoding="utf-8",
        )
        title, body = self.notes()
        self.assertEqual(title, "v1.7.0 — Prosona")
        self.assertTrue(body.startswith("Body line\nAfter\n"))
        Path("docs/releases/v1.7.0.md").write_text("# v1.7.01 — Prosona\n\nBody\n", encoding="utf-8")
        with self.assertRaises(rp.ReleaseError):
            self.notes()


class LogSafetyTest(unittest.TestCase):
    def test_untrusted_text_is_fenced_on_actions(self) -> None:
        os.environ["GITHUB_ACTIONS"] = "true"
        self.addCleanup(os.environ.pop, "GITHUB_ACTIONS")
        buf = io.StringIO()
        with contextlib.redirect_stdout(buf):
            rp.emit_block("x", "::add-mask::oops\n::error::fake")
        lines = buf.getvalue().splitlines()
        self.assertTrue(lines[1].startswith("::stop-commands::"))
        token = lines[1].split("::")[2]
        self.assertEqual(lines[-1], f"::{token}::")


if __name__ == "__main__":
    unittest.main(verbosity=1)
