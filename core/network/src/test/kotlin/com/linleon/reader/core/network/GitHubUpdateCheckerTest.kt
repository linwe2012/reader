package com.linleon.reader.core.network

import com.linleon.reader.core.network.update.GitHubUpdateChecker
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class GitHubUpdateCheckerTest {
    @Test
    fun findsHighestNewerReleaseAndFiltersPrereleasesWhenRequested() =
        runTest {
            val server = MockWebServer()
            server.start()
            try {
                val payload =
                    """
                    [
                      {
                        "tag_name": "v0.2.0-rc1",
                        "name": "Reader v0.2.0 RC1",
                        "body": "Preview notes",
                        "html_url": "https://github.com/linwe2012/reader/releases/tag/v0.2.0-rc1",
                        "prerelease": true,
                        "draft": false,
                        "assets": [
                          {"name": "reader-v0.2.0-arm64-v8a.apk", "browser_download_url": "https://example.com/arm64.apk", "size": 42000000}
                        ]
                      },
                      {
                        "tag_name": "v0.1.5",
                        "name": "Reader v0.1.5",
                        "body": "Stable release",
                        "html_url": "https://github.com/linwe2012/reader/releases/tag/v0.1.5",
                        "prerelease": false,
                        "draft": false,
                        "assets": []
                      },
                      {
                        "tag_name": "v0.9.0",
                        "name": "Draft",
                        "draft": true,
                        "prerelease": false,
                        "assets": []
                      }
                    ]
                    """.trimIndent()
                server.enqueue(MockResponse(code = 200, body = payload))
                server.enqueue(MockResponse(code = 200, body = payload))

                val checker = GitHubUpdateChecker(releasesApiUrl = server.url("/releases").toString())

                val withPre = checker.checkForUpdate("0.1.0", includePrereleases = true).getOrThrow()
                assertNotNull(withPre)
                assertEquals("0.2.0", withPre?.version)
                assertEquals(1, withPre?.assets?.size)

                val stableOnly = checker.checkForUpdate("0.1.0", includePrereleases = false).getOrThrow()
                assertNotNull(stableOnly)
                assertEquals("0.1.5", stableOnly?.version)
            } finally {
                server.close()
            }
        }

    @Test
    fun returnsNullWhenAlreadyUpToDateAndFailureOnHttpError() =
        runTest {
            val server = MockWebServer()
            server.start()
            try {
                server.enqueue(
                    MockResponse(
                        code = 200,
                        body = """[{"tag_name":"v0.1.0","name":"Current","prerelease":false,"draft":false,"assets":[]}]""",
                    ),
                )
                server.enqueue(MockResponse(code = 500, body = "boom"))

                val checker = GitHubUpdateChecker(releasesApiUrl = server.url("/releases").toString())
                assertNull(checker.checkForUpdate("0.1.0").getOrThrow())
                assertTrue(checker.checkForUpdate("0.1.0").isFailure)
            } finally {
                server.close()
            }
        }

    @Test
    fun supportsSemVerPreviewAndLegacyPreviewPrefixTags() =
        runTest {
            val server = MockWebServer()
            server.start()
            try {
                val payload =
                    """
                    [
                      {
                        "tag_name": "v0.2.19-preview",
                        "name": "Reader v0.2.19 (Preview APKs)",
                        "body": "SemVer preview",
                        "html_url": "https://github.com/linwe2012/reader/releases/tag/v0.2.19-preview",
                        "prerelease": true,
                        "draft": false,
                        "assets": [
                          {"name": "reader-v0.2.19-arm64-v8a-debug.apk", "browser_download_url": "https://example.com/arm64.apk", "size": 33000000}
                        ]
                      },
                      {
                        "tag_name": "preview-v0.2.9",
                        "name": "Reader v0.2.9 (Preview APKs)",
                        "prerelease": true,
                        "draft": false,
                        "assets": []
                      }
                    ]
                    """.trimIndent()
                server.enqueue(MockResponse(code = 200, body = payload))
                server.enqueue(MockResponse(code = 200, body = payload))

                val checker = GitHubUpdateChecker(releasesApiUrl = server.url("/releases").toString())
                val update = checker.checkForUpdate("0.2.18", includePrereleases = true).getOrThrow()
                assertNotNull(update)
                assertEquals("v0.2.19-preview", update?.tagName)
                assertEquals("0.2.19", update?.version)
                assertNull(checker.checkForUpdate("0.2.19", includePrereleases = true).getOrThrow())
            } finally {
                server.close()
            }
        }

    @Test
    fun ordersBetaAndStableReleasesAndRespectsIncludePrereleasesFlag() =
        runTest {
            val server = MockWebServer()
            server.start()
            try {
                val betaPayload =
                    """
                    [
                      {
                        "tag_name": "v0.2.106-beta.2",
                        "name": "Reader v0.2.106-beta.2 (Beta)",
                        "body": "Second beta",
                        "prerelease": true,
                        "draft": false,
                        "assets": []
                      },
                      {
                        "tag_name": "v0.2.106-beta.1",
                        "name": "Reader v0.2.106-beta.1 (Beta)",
                        "prerelease": true,
                        "draft": false,
                        "assets": []
                      },
                      {
                        "tag_name": "v0.2.105",
                        "name": "Reader v0.2.105",
                        "prerelease": false,
                        "draft": false,
                        "assets": []
                      }
                    ]
                    """.trimIndent()
                val withOfficialPayload =
                    """
                    [
                      {
                        "tag_name": "v0.2.106",
                        "name": "Reader v0.2.106",
                        "prerelease": false,
                        "draft": false,
                        "assets": []
                      },
                      {
                        "tag_name": "v0.2.106-beta.2",
                        "name": "Reader v0.2.106-beta.2 (Beta)",
                        "prerelease": true,
                        "draft": false,
                        "assets": []
                      }
                    ]
                    """.trimIndent()
                server.enqueue(MockResponse(code = 200, body = betaPayload))
                server.enqueue(MockResponse(code = 200, body = betaPayload))
                server.enqueue(MockResponse(code = 200, body = betaPayload))
                server.enqueue(MockResponse(code = 200, body = withOfficialPayload))

                val checker = GitHubUpdateChecker(releasesApiUrl = server.url("/releases").toString())

                // Stable-only user on 0.2.105 ignores beta releases.
                assertNull(checker.checkForUpdate("0.2.105", includePrereleases = false).getOrThrow())

                // Beta-opted-in user on 0.2.105 gets the highest beta.
                val fromStable = checker.checkForUpdate("0.2.105", includePrereleases = true).getOrThrow()
                assertEquals("v0.2.106-beta.2", fromStable?.tagName)
                assertEquals("0.2.106-beta.2", fromStable?.displayVersion)

                // User on beta.1 upgrades to beta.2.
                val fromBeta1 = checker.checkForUpdate("0.2.106-beta.1", includePrereleases = true).getOrThrow()
                assertEquals("v0.2.106-beta.2", fromBeta1?.tagName)

                // User on beta.2 upgrades to official 0.2.106.
                val toOfficial = checker.checkForUpdate("0.2.106-beta.2", includePrereleases = true).getOrThrow()
                assertEquals("v0.2.106", toOfficial?.tagName)
                assertEquals("0.2.106", toOfficial?.displayVersion)
            } finally {
                server.close()
            }
        }

    @Test
    fun ignoresStandaloneDictionaryDataReleases() =
        runTest {
            val server = MockWebServer()
            server.start()
            try {
                val payload =
                    """
                    [
                      {
                        "tag_name": "dict-medical",
                        "name": "Medical & Prescriptions Dictionary (MeSH + openFDA)",
                        "prerelease": false,
                        "draft": false,
                        "assets": [
                          {"name": "medical_prescriptions_dictionary.jsonl.gz", "browser_download_url": "https://example.com/arm64.apk", "size": 8000000}
                        ]
                      },
                      {
                        "tag_name": "v0.2.288-beta",
                        "name": "Reader v0.2.288-beta",
                        "prerelease": true,
                        "draft": false,
                        "assets": []
                      }
                    ]
                    """.trimIndent()
                server.enqueue(MockResponse(code = 200, body = payload))

                val checker = GitHubUpdateChecker(releasesApiUrl = server.url("/releases").toString())
                val parsed = checker.parseReleases(payload)
                assertEquals(1, parsed.size)
                assertEquals("v0.2.288-beta", parsed.first().tagName)

                val update = checker.checkForUpdate("0.2.288-beta", includePrereleases = true).getOrThrow()
                assertNull(update)
            } finally {
                server.close()
            }
        }
}
