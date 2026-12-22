#!/usr/bin/env python3
"""Checks that the C++ sources listed in libs/*/CMakeLists.txt are also in the Xcode projects.

The iOS app is built from xcode/<lib>/<lib>.xcodeproj, not from CMake: a file added only to CMake breaks
the iOS link much later, on a Mac. This runs in a second on Linux.
"""
import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parents[2]

# Not built for iOS upstream (other platforms, desktop tools) or compiled under another name.
NOT_ON_IOS = {
    "checked_ptr.cpp", "framework_visualize.cpp", "glyph_usage_tracker.cpp", "gpu_mem_tracker.cpp",
    "gui_thread_qt.cpp", "http_client_qt.cpp", "http_map_files_downloader.cpp", "http_uploader_dummy.cpp",
    "locale_std.cpp", "localization_qt.cpp", "network_policy_dummy.cpp", "platform_qt_version.cpp",
    "platform_android.cpp", "platform_linux.cpp", "platform_win.cpp", "secure_storage_dummy.cpp",
    "style_utils.cpp", "trace_android.cpp",
    "vulkan_context_factory.cpp",
}


def missing_sources(root):
    projects = [*root.glob("xcode/*/*.xcodeproj/project.pbxproj"),
                *root.glob("iphone/*/*.xcodeproj/project.pbxproj")]
    in_xcode = set()
    for project in projects:
        in_xcode.update(re.findall(r"/\* (\S+) in Sources \*/", project.read_text(encoding="utf-8")))

    missing = []
    for cmake in sorted(root.glob("libs/*/CMakeLists.txt")):
        text = re.sub(r"#.*", "", cmake.read_text(encoding="utf-8"))
        for source in re.findall(r"[\w./+-]+\.(?:cpp|mm|cc|c)\b", text):
            name = pathlib.PurePosixPath(source).name
            if name not in in_xcode and name not in NOT_ON_IOS:
                missing.append(f"{cmake.parent.relative_to(root)}/{source}")
    return missing


if __name__ == "__main__":
    missing = missing_sources(ROOT)
    for source in missing:
        print(f"{source}: in CMakeLists.txt but not in the Xcode project", file=sys.stderr)
    if missing:
        sys.exit(1)
    print("Xcode projects list every C++ source of libs/")
