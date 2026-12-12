#!/usr/bin/env python3
"""Unit tests of tools/privacy_check.py's parsing (no APK or SDK needed): python3 -I tools/test_privacy_check.py"""
import os
import sys
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import privacy_check as pc  # noqa: E402

DUMP = """
  Class descriptor  : 'Lio/github/namanwtf/valence/Home;'
      invoke-virtual {v0}, Ljava/net/HttpURLConnection;.connect:()V
  Class descriptor  : 'Lokhttp3/OkHttpClient;'
      invoke-virtual {v0}, Ljava/net/Socket;.connect:()V
  Class descriptor  : 'Lio/github/namanwtf/valence/Stream;'
      invoke-virtual {v0}, Ljava/net/URL;.openStream:()Ljava/io/InputStream;
  Class descriptor  : 'Lio/github/namanwtf/valence/Clean;'
      invoke-static {}, Ljava/lang/System;.nanoTime:()J
"""


class PrivacyCheckTest(unittest.TestCase):
    def test_split(self):
        self.assertEqual(4, len(pc.split_classes(DUMP)))

    def test_own_only(self):
        v = pc.network_violations(pc.split_classes(DUMP), own_only=True)
        self.assertEqual(2, len(v))
        self.assertIn("valence/Home", v[0])
        self.assertIn("valence/Stream", v[1])

    def test_all_classes(self):
        self.assertEqual(3, len(pc.network_violations(pc.split_classes(DUMP), own_only=False)))

    def test_subclasses_and_siblings(self):
        for ref in ["Ljava/net/MulticastSocket;.joinGroup", "Ljava/net/InetSocketAddress;.<init>", "Landroid/net/Network;.openConnection",
                    "Ljava/nio/channels/AsynchronousSocketChannel;.open", "Ljava/net/Inet6Address;.getByName"]:
            dump = "  Class descriptor  : 'Lio/github/namanwtf/valence/X;'\n      invoke-virtual {v0}, " + ref + ":()V\n"
            self.assertEqual(1, len(pc.network_violations(pc.split_classes(dump), own_only=True)), ref)

    def test_internet_never_allowed(self):
        self.assertIn("android.permission.INTERNET", pc.NEVER_ALLOWED)
        self.assertFalse(pc.ALLOWED_PERMISSIONS & pc.NEVER_ALLOWED)


if __name__ == "__main__":
    unittest.main()
