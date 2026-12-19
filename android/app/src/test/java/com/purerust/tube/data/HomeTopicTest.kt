package com.purerust.tube.data

import android.util.Log
import com.purerust.tube.bridge.RustCoreBridge
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.mockito.Mockito

class HomeTopicTest {
    private val home = """
        {
          "responseContext":{"visitorData":"home-visitor"},
          "header":{"feedFilterChipBarRenderer":{"contents":[
            {"chipCloudChipRenderer":{"text":{"simpleText":"All"},"isSelected":true}},
            {"chipCloudChipRenderer":{"text":{"runs":[{"text":"Bóng "},{"text":"đá"}]},
             "navigationEndpoint":{"continuationCommand":{"token":"opaque+/%3D"}}}},
            {"chipViewModel":{"text":"Gốm","tapCommand":{"innertubeCommand":{
              "browseEndpoint":{"browseId":"FEwhat_to_watch","params":"filter+%3D"}}}}},
            {"chipViewModel":{"text":"Gốm","tapCommand":{"browseEndpoint":{"params":"dup"}}}},
            {"chipViewModel":{"text":"Other","tapCommand":{"urlEndpoint":{"url":"https://example.org"}}}}
          ]}},
          "contents":[
            {"videoRenderer":{"videoId":"a","title":{"simpleText":"Older"},"publishedTimeText":{"simpleText":"1 year ago"}}},
            {"videoRenderer":{"videoId":"b","title":{"simpleText":"Newer"},"publishedTimeText":{"simpleText":"1 hour ago"}}}
          ]
        }
    """.trimIndent()

    private val account = YouTubeAccountSession(
        sapisid = "test-data", rawCookieHeader = "SAPISID=test-data", authUserIndex = 1, isAuthenticated = true,
    )

    private fun repository(reply: (Request) -> String): InnerTubeRepository {
        // Initialize the Kotlin fallback on the JVM without invoking Android logging.
        Mockito.mockStatic(Log::class.java).use { RustCoreBridge.isNativeLoaded }
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val json = if (request.url.encodedPath.endsWith("/guide")) "{}" else reply(request)
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200)
                .message("OK").body(json.toResponseBody()).build()
        }.build()
        return InnerTubeRepository(okHttpClient = client)
    }

    @Test fun homeUsesServerOrderAndSignedFilters() = runBlocking {
        val bodies = mutableListOf<JSONObject>()
        val repo = repository { request ->
            assertEquals("www.youtube.com", request.url.host)
            assertEquals("/youtubei/v1/browse", request.url.encodedPath)
            assertEquals(account.rawCookieHeader, request.header("Cookie"))
            assertEquals("1", request.header("X-Goog-AuthUser"))
            assertTrue(request.header("Authorization").orEmpty().startsWith("SAPISIDHASH "))
            if (bodies.isNotEmpty()) assertEquals("home-visitor", request.header("X-Goog-Visitor-Id"))
            bodies.add(JSONObject(Buffer().apply { request.body!!.writeTo(this) }.readUtf8()))
            home
        }
        val page = repo.fetchHomePage(account)!!
        assertEquals(listOf("Tất cả", "Bóng đá", "Gốm"), page.topics.map { it.label })
        assertEquals(listOf("a", "b"), page.items.map { it.videoId })
        repo.fetchHomePage(account, page.topics[1])
        repo.fetchHomePage(account, page.topics[2])
        assertEquals("FEwhat_to_watch", bodies[0].getString("browseId"))
        assertEquals("opaque+/%3D", bodies[1].getString("continuation"))
        assertFalse(bodies[1].has("browseId"))
        assertEquals("filter+%3D", bodies[2].getString("params"))
        assertFalse(bodies[2].has("continuation"))
    }

    @Test fun accountChangesAndGuestRequestsDoNotReusePersonalizedResults() = runBlocking {
        val repo = repository { request ->
            val id = request.header("X-Goog-AuthUser") ?: "guest"
            if (id == "guest") {
                assertNull(request.header("Cookie"))
                assertNull(request.header("Authorization"))
            }
            home.replace("[{\"text\":\"Bóng \"},{\"text\":\"đá\"}]", "[{\"text\":\"$id\"}]")
        }
        assertEquals("1", repo.fetchHomePage(account)!!.topics[1].label)
        assertEquals("2", repo.fetchHomePage(account.copy(authUserIndex = 2))!!.topics[1].label)
        assertEquals("guest", repo.fetchHomePage(null)!!.topics[1].label)
    }

    @Test fun signedInUpNextUsesOnlyYoutubeNextAndDoesNotReuseOtherAccounts() = runBlocking {
        val repo = repository { request ->
            assertEquals("/youtubei/v1/next", request.url.encodedPath)
            val id = request.header("X-Goog-AuthUser")
            home.replace("Older", "Account $id")
        }
        val current = FeedItem("current", "Episode 9", "Series")
        assertEquals(listOf("Account 1", "Newer"), repo.fetchRelatedVideosForWatching(current, account).map { it.title })
        val switched = account.copy(authUserIndex = 2)
        assertEquals("Account 2", repo.fetchRelatedVideosForWatching(current, switched).first().title)
    }

    @Test fun searchPreservesYoutubeMatchAndOrderEvenWhenExactMatchesAreNewer() = runBlocking {
        var calls = 0
        val repo = repository { request ->
            calls++
            assertEquals("/youtubei/v1/search", request.url.encodedPath)
            assertEquals(account.rawCookieHeader, request.header("Cookie"))
            assertEquals("1", request.header("X-Goog-AuthUser"))
            assertTrue(request.header("Authorization").orEmpty().startsWith("SAPISIDHASH "))
            val body = JSONObject(Buffer().apply { request.body!!.writeTo(this) }.readUtf8())
            assertEquals("Đà Lạt + chill", body.getString("query"))
            assertFalse(body.has("params"))
            assertFalse(body.has("continuation"))
            """
            {
              "refinements":["Đà Lạt về đêm", "Nhạc Việt"],
              "contents":{"twoColumnSearchResultsRenderer":{
                "secondaryContents":{"videoRenderer":{"videoId":"sidebar","title":{"simpleText":"Other"}}},
                "primaryContents":{"sectionListRenderer":{"contents":[
                  {"itemSectionRenderer":{"contents":[
                    {"channelRenderer":{"channelId":"UCtest","title":{"simpleText":"Đà Lạt + chill"}}},
                    {"videoRenderer":{"videoId":"first","title":{"simpleText":"Phố sương mù"},
                      "publishedTimeText":{"simpleText":"8 years ago"}}},
                    {"videoRenderer":{"videoId":"second","title":{"simpleText":"Đà Lạt + chill"},
                      "publishedTimeText":{"simpleText":"1 hour ago"}}},
                    {"videoRenderer":{"videoId":"third","title":{"simpleText":"Bản nhạc"},
                      "ownerText":{"simpleText":"Đà Lạt + chill"}}}
                  ]}},
                  {"itemSectionRenderer":{"contents":[
                    {"videoRenderer":{"videoId":"first","title":{"simpleText":"Duplicate"}}},
                    {"lockupViewModel":{"contentId":"abcdefghijk","contentType":"LOCKUP_CONTENT_TYPE_VIDEO",
                      "metadata":{"lockupMetadataViewModel":{"title":{"content":"Video 4"}}}}}
                  ]}}
                ]}}
              }}
            }
            """.trimIndent()
        }
        val page = repo.searchVideos("  Đà Lạt + chill  ", account)!!
        assertEquals(1, calls)
        assertEquals(listOf("first", "second", "third", "abcdefghijk"), page.items.map { it.videoId })
        assertEquals(listOf("Đà Lạt về đêm", "Nhạc Việt"), page.refinements)
    }

    @Test fun searchContinuesAfterThirtyResultsWithTheOriginalAccountAndVisitor() = runBlocking {
        val results = (1..36).joinToString(",") {
            """{"videoRenderer":{"videoId":"v$it","title":{"simpleText":"Title $it"}}}"""
        }
        val repo = repository { request ->
            val body = JSONObject(Buffer().apply { request.body!!.writeTo(this) }.readUtf8())
            assertEquals(account.rawCookieHeader, request.header("Cookie"))
            if (!body.has("continuation")) {
                """{"responseContext":{"visitorData":"vdata"},"contents":[
                    {"itemSectionRenderer":{"contents":[$results]}},
                    {"continuationItemRenderer":{"continuationEndpoint":{"continuationCommand":{"token":"c+%3D"}}}}
                ]}"""
            } else {
                assertEquals("c+%3D", body.getString("continuation"))
                assertEquals("vdata", request.header("X-Goog-Visitor-Id"))
                assertFalse(body.has("query"))
                assertFalse(body.has("params"))
                """{"onResponseReceivedCommands":[{"appendContinuationItemsAction":{"continuationItems":[
                    {"videoRenderer":{"videoId":"v37","title":{"simpleText":"Last"}}},
                    {"continuationItemRenderer":{"continuationEndpoint":{"continuationCommand":{"token":"c+%3D"}}}}
                ]}}]}"""
            }
        }
        val first = repo.searchVideos("query", account)!!
        assertEquals((1..36).map { "v$it" }, first.items.map { it.videoId })
        val more = repo.searchVideos("query", account, first.next!!)!!
        assertEquals(listOf("v37"), more.items.map { it.videoId })
        assertNull(more.next)
    }

    @Test fun searchDoesNotReuseResultsBetweenLoginsOrSubstituteGuestMatches() = runBlocking {
        val repo = repository { request ->
            val id = request.header("X-Goog-AuthUser")
            if (id == null) assertNull(request.header("Cookie"))
            val loggedOut = id == "2" || id == null
            """{"responseContext":{"mainAppWebResponseContext":{"loggedOut":$loggedOut}},
                "contents":[{"videoRenderer":{"videoId":"$id","title":{"simpleText":"Test"}}}]}"""
        }
        assertEquals("1", repo.searchVideos("same", account)!!.items.single().videoId)
        val expired = repo.searchVideos("same", account.copy(authUserIndex = 2))!!
        assertTrue(expired.signedOut)
        assertTrue(expired.items.isEmpty())
        assertFalse(repo.searchVideos("same", null)!!.signedOut)
    }

    @Test fun expiredSessionDoesNotPresentGuestVideosAsPersonalized() = runBlocking {
        val repo = repository {
            home.replace("\"visitorData\"", "\"mainAppWebResponseContext\":{\"loggedOut\":true},\"visitorData\"")
        }
        val page = repo.fetchHomePage(account)!!
        assertTrue(page.signedOut)
        assertTrue(page.items.isEmpty())
        assertFalse(repo.fetchHomePage(null)!!.signedOut)
    }
}
