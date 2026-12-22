import itertools
import unittest

from library.build_selection import should_proceed


class TestShouldProceed(unittest.TestCase):
    """should_proceed() returns True when no Java build is needed."""

    def assert_result(self, expected, *items):
        # The order in which changes are detected must not matter
        for order in itertools.permutations(items):
            with self.subTest(what_to_build=order):
                self.assertEqual(expected, should_proceed(list(order)))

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


if __name__ == "__main__":
    unittest.main()
