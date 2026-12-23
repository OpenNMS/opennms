"""
Helpers for deciding what to build from the detected changes
"""

NO_JAVA_BUILD_NEEDED = {"docs", "ui", "circleci_configuration"}


def classify_change(change) -> str:
    """
    Returns the item to build for the path of a changed file
    """
    if "src/test/" in change and "smoke-test/" not in change:
        return "Integration_tests"
    if "src/test/" in change and "smoke-test/" in change:
        return "smoke_tests"
    if "trivy-config/trivyignore" in change:
        return "trivy-scan"
    if "opennms-container" in change:
        return "oci"
    if ".circleci" in change and ".circleci/epoch" not in change:
        return "circleci_configuration"
    if change.startswith("docs/"):
        return "docs"
    if change.startswith(("ui/", "e2e/")):
        # e2e/ (on develop) holds the UI's Playwright tests: it needs no Java build
        return "ui"
    return "build"


def can_skip_java_build(What_to_build) -> bool:
    """
    Returns True if the changes need only docs, UI or CI configuration work
    """
    return set(What_to_build) <= NO_JAVA_BUILD_NEEDED
