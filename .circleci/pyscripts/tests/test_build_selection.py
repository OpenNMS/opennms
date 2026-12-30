"""Tests for library/build_selection.py. Run: cd .circleci/pyscripts && python3 -m unittest discover -s tests -v"""

import itertools
import os
import sys
import unittest

sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))

from library.build_selection import can_skip_java_build, classify_change  # noqa: E402


class TestCanSkipJavaBuild(unittest.TestCase):
    def assert_result(self, expected, *items):
        # The order in which changes are detected must not matter
        for order in itertools.permutations(items):
            with self.subTest(what_to_build=order):
                self.assertEqual(expected, can_skip_java_build(list(order)))

    def test_java_changes_need_a_build(self):
        self.assert_result(False, "build")
        self.assert_result(False, "build", "docs")
        self.assert_result(False, "build", "ui")
        self.assert_result(False, "build", "circleci_configuration")
        self.assert_result(False, "build", "docs", "circleci_configuration")
        self.assert_result(False, "build", "docs", "ui", "circleci_configuration")

    def test_docs_ui_and_ci_changes_do_not_need_a_build(self):
        light = ("docs", "ui", "circleci_configuration")
        for size in range(1, len(light) + 1):
            for items in itertools.combinations(light, size):
                self.assert_result(True, *items)

    def test_other_changes_need_a_build(self):
        for item in ("Integration_tests", "smoke_tests", "oci", "trivy-scan"):
            self.assert_result(False, item)
            self.assert_result(False, item, "docs")


class TestClassifyChange(unittest.TestCase):
    def assert_classified(self, expected, *changes):
        for change in changes:
            with self.subTest(change=change):
                self.assertEqual(expected, classify_change(change))

    def test_docs_and_ui_match_only_top_level_folders(self):
        self.assert_classified("docs", "docs/modules/a.adoc")
        self.assert_classified("ui", "ui/src/main.ts", "e2e/tests/app-shell.spec.ts")
        self.assert_classified(
            "build",
            "core/api/src/main/java/RequisitionBuilder.java",
            "opennms-openapi-docs/pom.xml",
            "features/example/docs/a.txt",
            "features/example/ui/a.txt",
        )

    def test_tests(self):
        self.assert_classified("Integration_tests", "core/api/src/test/java/AIT.java")
        self.assert_classified("smoke_tests", "smoke-test/src/test/java/AIT.java")

    def test_containers(self):
        self.assert_classified("oci", "opennms-container/core/Dockerfile")

    def test_circleci(self):
        self.assert_classified("trivy-scan", ".circleci/trivy-config/trivyignore")
        self.assert_classified("circleci_configuration", ".circleci/config.yml")
        # The epoch file forces a build
        self.assert_classified("build", ".circleci/epoch")


if __name__ == "__main__":
    unittest.main()
