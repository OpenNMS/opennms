"""Tests for library/e2e_selection.py. Run: cd .circleci/pyscripts && python3 -m unittest discover -s tests -v"""

import os
import sys
import unittest

sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))

from library.e2e_selection import e2e_components  # noqa: E402


def mappings(**enabled):
    base = {"build-deploy": False, "build-publish": False, "ui": False, "experimental": False}
    base.update(enabled)
    return base


class E2eSelectionTest(unittest.TestCase):
    def test_ui_only_change_selects_e2e_ui(self):
        self.assertEqual(e2e_components(["ui/src/App.vue"], mappings(ui=True), []),
                         {"e2e": False, "e2e-ui": True})

    def test_full_build_with_ui_change_selects_e2e(self):
        self.assertEqual(e2e_components(["ui/src/App.vue", "core/Foo.java"], mappings(**{"build-deploy": True, "ui": True}), []),
                         {"e2e": True, "e2e-ui": False})

    def test_full_build_backend_only_skips_e2e(self):
        self.assertEqual(e2e_components(["core/foo.java"], mappings(**{"build-deploy": True}), []),
                         {"e2e": False, "e2e-ui": False})

    def test_full_build_rest_module_selects_e2e(self):
        self.assertEqual(e2e_components(["opennms-webapp-rest/x.java"], mappings(**{"build-deploy": True}), []),
                         {"e2e": True, "e2e-ui": False})

    def test_full_build_features_rest_module_selects_e2e(self):
        for changed in ("features/config/rest/impl/src/main/java/X.java",
                        "features/device-config/rest/src/main/java/X.java",
                        "features/ha-management/ha-rest/pom.xml",
                        "features/rest/model/src/main/java/X.java",
                        "features/rest-provider/pom.xml"):
            with self.subTest(changed=changed):
                self.assertEqual(e2e_components([changed], mappings(**{"build-deploy": True}), []),
                                 {"e2e": True, "e2e-ui": False})

    def test_full_build_features_without_rest_skips_e2e(self):
        for changed in ("features/config/service/src/main/java/X.java",
                        "features/restricted/pom.xml",
                        "features/forest/rest.txt"):
            with self.subTest(changed=changed):
                self.assertEqual(e2e_components([changed], mappings(**{"build-deploy": True}), []),
                                 {"e2e": False, "e2e-ui": False})

    def test_keyword_on_ui_only_pipeline_selects_e2e_with_its_own_build(self):
        # the last commit may be UI-only while earlier commits of the PR change Java:
        # the published image would not have those changes
        self.assertEqual(e2e_components(["ui/src/App.vue"], mappings(ui=True), ["e2e"]),
                         {"e2e": True, "e2e-ui": False})

    def test_build_publish_always_selects_e2e(self):
        self.assertEqual(e2e_components(["core/foo.java"], mappings(**{"build-publish": True}), []),
                         {"e2e": True, "e2e-ui": False})

    def test_keyword_forces_e2e(self):
        self.assertEqual(e2e_components(["core/foo.java"], mappings(**{"build-deploy": True}), ["e2e"]),
                         {"e2e": True, "e2e-ui": False})

    def test_experimental_selects_nothing(self):
        self.assertEqual(e2e_components(["ui/src/App.vue"], mappings(experimental=True, ui=True), ["e2e"]),
                         {"e2e": False, "e2e-ui": False})

    def test_docs_only_selects_nothing(self):
        self.assertEqual(e2e_components(["docs/modules/x.adoc"], mappings(), []),
                         {"e2e": False, "e2e-ui": False})


if __name__ == "__main__":
    unittest.main()
