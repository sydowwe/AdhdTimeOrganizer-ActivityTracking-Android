package com.timeorganizer.usagetracker.data.api

import com.timeorganizer.usagetracker.data.api.dto.AndroidSyncRequest
import com.timeorganizer.usagetracker.data.api.dto.AndroidSyncResponse
import com.timeorganizer.usagetracker.data.api.dto.AndroidTrackerRuleDto
import com.timeorganizer.usagetracker.data.api.dto.CreateTrackerRuleRequest
import com.timeorganizer.usagetracker.data.api.dto.CreateTrackerRuleResponse
import com.timeorganizer.usagetracker.data.api.dto.EveningMomentResponse
import com.timeorganizer.usagetracker.data.api.dto.IgnorePackageRequest
import com.timeorganizer.usagetracker.data.api.dto.IgnorePackageResponse
import com.timeorganizer.usagetracker.data.api.dto.InsteadRequest
import com.timeorganizer.usagetracker.data.api.dto.InsteadResponse
import com.timeorganizer.usagetracker.data.api.dto.UnmappedTodayResponse
import com.timeorganizer.usagetracker.data.api.dto.AppCategoryLinkDto
import com.timeorganizer.usagetracker.data.api.dto.AppCategoryLinkRequest
import com.timeorganizer.usagetracker.data.api.dto.BudgetClaimRequest
import com.timeorganizer.usagetracker.data.api.dto.BudgetClaimResponse
import com.timeorganizer.usagetracker.data.api.dto.BudgetsResponse
import com.timeorganizer.usagetracker.data.api.dto.CaptureRequest
import com.timeorganizer.usagetracker.data.api.dto.CaptureResponse
import com.timeorganizer.usagetracker.data.api.dto.CreateTrackerActivityRequest
import com.timeorganizer.usagetracker.data.api.dto.CreateTrackerActivityResponse
import com.timeorganizer.usagetracker.data.api.dto.DistractionResponse
import com.timeorganizer.usagetracker.data.api.dto.HealthCheckInRequest
import com.timeorganizer.usagetracker.data.api.dto.HealthCheckInResponse
import com.timeorganizer.usagetracker.data.api.dto.HealthDoseRequest
import com.timeorganizer.usagetracker.data.api.dto.HealthDoseResponse
import com.timeorganizer.usagetracker.data.api.dto.HealthTodayResponse
import com.timeorganizer.usagetracker.data.api.dto.PushDeviceRequest
import com.timeorganizer.usagetracker.data.api.dto.ReceiptKnownRequest
import com.timeorganizer.usagetracker.data.api.dto.ReceiptKnownResponse
import com.timeorganizer.usagetracker.data.api.dto.ReceiptScanRequest
import com.timeorganizer.usagetracker.data.api.dto.ReceiptScannedResponse
import com.timeorganizer.usagetracker.data.api.dto.RepointTrackerRuleRequest
import com.timeorganizer.usagetracker.data.api.dto.SetDistractionRequest
import com.timeorganizer.usagetracker.data.api.dto.SkipBlockRequest
import com.timeorganizer.usagetracker.data.api.dto.StartBlockRequest
import com.timeorganizer.usagetracker.data.api.dto.StopNoteRequest
import com.timeorganizer.usagetracker.data.api.dto.TrackerActivityOptionsResponse
import com.timeorganizer.usagetracker.data.api.dto.TrackerNowResponse
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query

/** Routes that need the access token. */
interface ApiService {

    @POST("tracker/android/sync")
    suspend fun syncSessions(
        @Body request: AndroidSyncRequest
    ): Response<AndroidSyncResponse>

    /**
     * Today's busiest packages no active rule maps; the evening review's whole content. [exclude] is the snoozed
     * packages (`review/SnoozeState`): the server leaves them out of the list and of its "worth asking" threshold.
     */
    @GET("tracker/android/unmapped")
    suspend fun unmappedToday(
        @Query("exclude") exclude: List<String> = emptyList()
    ): Response<UnmappedTodayResponse>

    /** The picker's one read: activities, roles, categories, the "Phone app" role and the app-category links. */
    @GET("tracker/android/activities")
    suspend fun activityOptions(): Response<TrackerActivityOptionsResponse>

    /** A new activity, optionally mapping a package. 409 `nameTaken` / `nameArchived` / `alreadyMapped`; 404: a role or category gone. */
    @POST("tracker/android/activities")
    suspend fun createActivity(
        @Body request: CreateTrackerActivityRequest
    ): Response<CreateTrackerActivityResponse>

    /** The activity's own distraction flag, nothing else. 404 `activityGone`. */
    @PATCH("tracker/android/activities/{id}/distraction")
    suspend fun setDistraction(
        @Path("id") activityId: Long,
        @Body request: SetDistractionRequest
    ): Response<DistractionResponse>

    /** Re-points an activity rule from now on. 204; 404 `ruleGone` / `activityGone`. */
    @PATCH("tracker/android/rules/{id}")
    suspend fun repointRule(
        @Path("id") ruleId: Long,
        @Body request: RepointTrackerRuleRequest
    ): Response<Unit>

    /** Unlink: switches an activity rule off. 204 whether or not it was still in force; an ignore rule is never touched. */
    @DELETE("tracker/android/rules/{id}")
    suspend fun unlinkRule(
        @Path("id") ruleId: Long
    ): Response<Unit>

    /** Links an app category to a role and/or category; both `null` deletes it (204). 404: a role or category gone. */
    @PUT("tracker/android/app-category-links/{appCategory}")
    suspend fun putAppCategoryLink(
        @Path("appCategory") appCategory: String,
        @Body request: AppCategoryLinkRequest
    ): Response<AppCategoryLinkDto>

    /** Maps one package. 409: an active rule already covers it. 404: not the user's activity. */
    @POST("tracker/android/rules")
    suspend fun createRule(
        @Body request: CreateTrackerRuleRequest
    ): Response<CreateTrackerRuleResponse>

    /** Every active rule of the user. 304 when [etag] still matches: the cached list stands. */
    @GET("tracker/android/rules")
    suspend fun rules(
        @Header("If-None-Match") etag: String?
    ): Response<List<AndroidTrackerRuleDto>>

    /**
     * Ignores one package and deletes its stored sessions. Idempotent; any existing rule becomes the ignore rule. A 409
     * is a race on the server's unique index — send it again.
     */
    @PUT("tracker/android/ignored/{packageName}")
    suspend fun ignorePackage(
        @Path("packageName") packageName: String,
        @Body request: IgnorePackageRequest
    ): Response<IgnorePackageResponse>

    /** Switches the package's ignore rule off (204 whether or not there was one); a mapping is never touched. */
    @DELETE("tracker/android/ignored/{packageName}")
    suspend fun stopIgnoringPackage(
        @Path("packageName") packageName: String
    ): Response<Unit>

    /** What every nudge asks before it speaks: silence, the plan, the desk. 304 when [etag] still matches. */
    @GET("tracker/android/now")
    suspend fun now(
        @Header("If-None-Match") etag: String?
    ): Response<TrackerNowResponse>

    /**
     * The start ramp's **Start now**: the planned block goes in progress, started now on the user's clock. 204, and 204
     * again on a retry; 409 when there is nothing to start (finished, skipped, not today's, not the caller's).
     */
    @POST("tracker/android/start-block")
    suspend fun startBlock(
        @Body request: StartBlockRequest
    ): Response<Unit>

    /**
     * The start ramp's **Not this one**: the planned block is cancelled, so it isn't announced as missed and the desk doesn't
     * ask about it again. 204, and 204 again on a retry; 409 when there is nothing to skip (started or finished meanwhile, not
     * today's, not the caller's).
     */
    @POST("tracker/android/skip-block")
    suspend fun skipBlock(
        @Body request: SkipBlockRequest
    ): Response<Unit>

    /**
     * Quick capture: the thought becomes a to-do on the user's capture list ("Inbox"). 200 whether it was added, already
     * open (a retry) or reopened; 409 `noPriority` when the account has no task priority; 400 for a blank text. A route
     * both trackers call (the desktop's hotkey too), so it is not under `tracker/android/` — servers from 2026-11-08; an
     * older one answers 404 here, which the queue keeps and retries.
     */
    @POST("tracker/capture")
    suspend fun capture(
        @Body request: CaptureRequest
    ): Response<CaptureResponse>

    /**
     * "Where I stopped" on a planned block (prompt 33; desktop prompt 27), shared by both trackers. 204 when kept (a retry
     * writes the same text again); 400 for a blank or too long text; 404 `{ "reason": "noBlock" }` when the block is gone or
     * not the caller's. A bare 404 is a server from before the route (2026-11-29).
     */
    @POST("tracker/stop-note")
    suspend fun stopNote(
        @Body request: StopNoteRequest
    ): Response<Unit>

    /**
     * The "Phone away" card (prompt 34): one thing from the user's leisure list that fits [InsteadRequest.minutes], recorded
     * as shown on the server. 200 `{ card }`, `card` null when nothing fits. A bare 404 is a server from before the route
     * (2026-12-01): no card.
     */
    @POST("tracker/android/instead")
    suspend fun instead(
        @Body request: InsteadRequest
    ): Response<InsteadResponse>

    /** The daily limits a phone app counts toward, with today's figures; [deviceId] is the id the phone syncs under. */
    @GET("tracker/android/budgets")
    suspend fun budgets(
        @Query("deviceId") deviceId: String
    ): Response<BudgetsResponse>

    /**
     * The phone is about to say a budget's stage: marks it said for today, so the server's own push stays quiet. 200
     * `{ claimed }`; 404 `budgetGone` (deleted, its activity archived); 400 for a stage the server doesn't know.
     */
    @POST("tracker/android/budgets/{id}/claim")
    suspend fun claimBudget(
        @Path("id") budgetId: Long,
        @Body request: BudgetClaimRequest
    ): Response<BudgetClaimResponse>

    /**
     * Push (prompt 22): this phone can be pushed at the request's FCM token. 204; idempotent, and a repeat is the server's
     * "last seen". A phone signed into another account before moves to this one.
     */
    @PUT("tracker/android/push-device")
    suspend fun registerPushDevice(
        @Body request: PushDeviceRequest
    ): Response<Unit>

    /**
     * A button on a notification the server pushed. 204 done (the notification is read); 404 not ours or not a button it
     * showed; 409 what it was about can no longer take it.
     */
    @POST("tracker/android/notifications/{id}/action/{action}")
    suspend fun takeNotificationAction(
        @Path("id") notificationId: Long,
        @Path("action") action: String
    ): Response<Unit>

    /** When the user's evening begins (bed time less their evening-shutdown offset); the review runs then. */
    @GET("tracker/evening-shutdown-moment")
    suspend fun eveningMoment(): Response<EveningMomentResponse>

    /**
     * The receipt scanner (RI05), asked **before** eKasa: 200 with the stored receipt, or `id` null (then call eKasa). 422
     * `InvalidCode`. A bare 404 is a server from before RI05.
     */
    @POST("tracker/android/receipt/known")
    suspend fun receiptKnown(
        @Body request: ReceiptKnownRequest
    ): Response<ReceiptKnownResponse>

    /**
     * eKasa's answer, posted verbatim: 201 stored, 200 stored before (`alreadyScanned`), 422 with the body's `errorCode`
     * (`NotFound`, `NotRegisteredYet`, …) when nothing was stored.
     */
    @POST("tracker/android/receipt/scan")
    suspend fun receiptScan(
        @Body request: ReceiptScanRequest
    ): Response<ReceiptScannedResponse>

    /**
     * Health on the phone (server health phase 4): today's medications with their slots, and whether today's energy is still
     * asked about. 304 when [etag] still matches. A server from before the route answers a bare 404.
     */
    @GET("tracker/android/health/today")
    suspend fun healthToday(
        @Header("If-None-Match") etag: String?
    ): Response<HealthTodayResponse>

    /**
     * A dose. 201 `Logged`, 200 `AlreadyLogged` or a replayed `writeId`; 422 with an `errorCode`; 404 the medication is gone. What
     * each does to the queue is `health/HealthSendRules`'.
     */
    @POST("tracker/android/health/dose")
    suspend fun healthDose(
        @Body request: HealthDoseRequest
    ): Response<HealthDoseResponse>

    /** An energy check-in, with or without a mood. 201; 200 a replayed `writeId`; 422 with an `errorCode`. */
    @POST("tracker/android/health/check-in")
    suspend fun healthCheckIn(
        @Body request: HealthCheckInRequest
    ): Response<HealthCheckInResponse>
}
