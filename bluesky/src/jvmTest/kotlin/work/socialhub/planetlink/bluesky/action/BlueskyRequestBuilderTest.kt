package work.socialhub.planetlink.bluesky.action

import work.socialhub.kbsky.auth.BearerTokenAuthProvider
import work.socialhub.kbsky.model.app.bsky.actor.ActorDefsProfileView
import work.socialhub.kbsky.model.app.bsky.notification.NotificationListNotificationsNotification
import work.socialhub.planetlink.bluesky.model.BlueskyPaging
import work.socialhub.planetlink.model.Account
import work.socialhub.planetlink.model.ID
import work.socialhub.planetlink.model.Identify
import work.socialhub.planetlink.model.Paging
import work.socialhub.planetlink.model.Service
import work.socialhub.planetlink.model.request.ProfileForm
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class BlueskyRequestBuilderTest {

    private val auth = BearerTokenAuthProvider("dummy")

    @Test
    fun profileUpdateRequest_mapsPronouns() {
        val form = ProfileForm().apply {
            displayName = "New name"
            pronouns = "they/them"
        }

        val request = profileUpdateRequest(
            auth = auth,
            form = form,
            avatar = null,
            banner = null,
        )

        assertEquals("New name", request.displayName)
        assertEquals("they/them", request.pronouns)
        assertNull(request.description)
    }

    @Test
    fun profileUpdateRequest_defaultPronounsAreNull() {
        val request = profileUpdateRequest(
            auth = auth,
            form = ProfileForm().apply { displayName = "New name" },
            avatar = null,
            banner = null,
        )

        assertNull(request.pronouns)
    }

    @Test
    fun profileUpdateRequest_passesEmptyPronounsToClear() {
        val form = ProfileForm().apply {
            pronouns = ""
        }

        val request = profileUpdateRequest(
            auth = auth,
            form = form,
            avatar = null,
            banner = null,
        )

        assertEquals("", request.pronouns)
    }

    @Test
    fun notificationRequest_setsReasonsAndPaging() {
        val request = notificationRequest(
            auth = auth,
            cursor = "cursor-1",
            reasons = listOf("reply", "quote", "mention"),
        )

        assertEquals("cursor-1", request.cursor)
        assertEquals(100, request.limit)
        assertEquals(listOf("reply", "quote", "mention"), request.reasons)
    }

    @Test
    fun notificationRequest_nullReasonsDoesNotFilter() {
        val request = notificationRequest(
            auth = auth,
            cursor = null,
            reasons = null,
        )

        assertNull(request.cursor)
        assertNull(request.reasons)
    }

    @Test
    fun notificationRequest_usesRemainingCountAsLimit() {
        val request = notificationRequest(
            auth = auth,
            cursor = "cursor-1",
            reasons = listOf("like"),
            limit = 7,
        )

        assertEquals(7, request.limit)
    }

    @Test
    fun notificationReasons_usesReasonsForInitialLoad() {
        val types = listOf("reply", "quote")

        assertEquals(types, notificationReasons(Paging(), types))
        assertEquals(types, notificationReasons(BlueskyPaging(), types))
    }

    @Test
    fun notificationReasons_skipsReasonsForRefreshBoundary() {
        val service = Service("bluesky", Account())
        val paging = BlueskyPaging().apply {
            latestRecord = Identify(service).apply {
                id = ID("at://did:plc:test/app.bsky.notification/1")
            }
        }

        assertNull(notificationReasons(paging, listOf("reply", "quote")))
    }

    @Test
    fun notificationRequestLimit_usesRemainingCountForInitialLoad() {
        assertEquals(5, notificationRequestLimit(Paging(), 5))
    }

    @Test
    fun notificationRequestLimit_scansFullPagesForRefresh() {
        val service = Service("bluesky", Account())
        val paging = BlueskyPaging().apply {
            latestRecord = Identify(service).apply {
                id = ID("at://did:plc:test/app.bsky.notification/1")
            }
        }

        assertEquals(100, notificationRequestLimit(paging, 5))
    }

    private fun notification(
        uri: String,
        reason: String,
        reasonSubject: String? = null,
    ) = NotificationListNotificationsNotification(
        uri = uri,
        cid = "cid-$uri",
        author = ActorDefsProfileView(
            did = "did:plc:sender",
            handle = "sender.example.com",
        ),
        reason = reason,
        reasonSubject = reasonSubject,
        indexedAt = "2026-01-01T00:00:00.000Z",
    )

    @Test
    fun notificationPostUris_usesTheSubjectOfLikesAndReposts() {
        val liked = "at://did:plc:me/app.bsky.feed.post/liked"
        val reposted = "at://did:plc:me/app.bsky.feed.post/reposted"
        val notifications = listOf(
            notification(
                uri = "at://did:plc:sender/app.bsky.feed.like/like",
                reason = "like",
                reasonSubject = liked,
            ),
            notification(
                uri = "at://did:plc:sender/app.bsky.feed.repost/repost",
                reason = "repost",
                reasonSubject = reposted,
            ),
        )

        assertEquals(
            listOf(liked, reposted),
            notificationPostUris(notifications),
        )
    }

    @Test
    fun notificationPostUris_usesTheNotificationUriForPostReasons() {
        val notifications = listOf("mention", "reply", "quote").map { reason ->
            notification(
                uri = "at://did:plc:sender/app.bsky.feed.post/$reason",
                reason = reason,
                reasonSubject = "at://did:plc:me/app.bsky.graph.starterpack/ignored",
            )
        }

        assertEquals(
            notifications.map { it.uri },
            notificationPostUris(notifications),
        )
    }

    @Test
    fun notificationPostUris_ignoresAStarterPackFollowSubject() {
        // A follow notification can carry the starter pack it came from as its
        // subject. getPosts rejects that URI and fails the whole batch.
        val notifications = listOf(
            notification(
                uri = "at://did:plc:sender/app.bsky.graph.follow/follow",
                reason = "follow",
                reasonSubject = "at://did:plc:me/app.bsky.graph.starterpack/pack",
            ),
        )

        assertEquals(emptyList(), notificationPostUris(notifications))
    }

    @Test
    fun notificationPostUris_deduplicatesRepeatedPosts() {
        val post = "at://did:plc:me/app.bsky.feed.post/shared"
        val notifications = listOf(
            notification(
                uri = "at://did:plc:a/app.bsky.feed.like/1",
                reason = "like",
                reasonSubject = post,
            ),
            notification(
                uri = "at://did:plc:b/app.bsky.feed.like/2",
                reason = "like",
                reasonSubject = post,
            ),
        )

        assertEquals(listOf(post), notificationPostUris(notifications))
    }

    @Test
    fun truncateNotificationsAtBoundary_keepsNewerNotifications() {
        val notifications = listOf(
            notification("new-1"),
            notification("new-2"),
            notification("boundary"),
            notification("old"),
        )

        val result = truncateNotificationsAtBoundary(notifications, "boundary")

        assertEquals(listOf("new-1", "new-2"), result?.map { it.uri })
    }

    @Test
    fun truncateNotificationsAtBoundary_returnsNullWhenBoundaryIsMissing() {
        val notifications = listOf(
            notification("new-1"),
            notification("new-2"),
        )

        assertNull(truncateNotificationsAtBoundary(notifications, "boundary"))
    }

    private fun notification(uri: String) =
        NotificationListNotificationsNotification(uri = uri)
}
