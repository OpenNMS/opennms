"""
Helpers for deciding what to build from the detected changes
"""

NO_BUILD_NEEDED = {"docs", "ui", "circleci_configuration"}


def should_proceed(What_to_build) -> bool:
    """
    Returns True if the changes need only docs, UI or CI configuration work,
    so that the Java build can be skipped
    """
    return set(What_to_build) <= NO_BUILD_NEEDED
