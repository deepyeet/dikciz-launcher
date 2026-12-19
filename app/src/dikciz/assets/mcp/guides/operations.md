# Activity and recovery

Use frecency_activity_read for persistent command metadata joined with audit digest, authorizedBy and hash-chain fields. Filter by exact actor, outcome, command or since/until and follow offset/hasMore; verifyChain=true verifies the returned page and prune checkpoint. Denied attempts coalesce into chained summaries plus live unfinalised aggregates. The problem outcome filter includes rejected, failed and interrupted work. Interrupted work has an unknown outcome; never replay uncertain writes automatically.

The frecency_resource_usage tool reports process measurements and executor-thread CPU by caller, with explicit attribution limits. The frecency_resource_control tool disables a widget or pins activation units. Use dedicated recording, shell or job stop operations where possible. The frecency_activity_cancel tool requests best-effort interruption by activityId and never rolls back effects.

Event replay survives process death. The frecency_event_consumer_read tool reads after a named durable cursor without acknowledging. After successfully handling events, acknowledge the page's nextCursor through frecency_event_consumer_ack. Check historyGap/lostEvents first. Re-reading without acknowledgement may return duplicates. Keep side effects idempotent.

Activity/resource administration requires owner access.

resourceControl accepts target widget (with pageId) or activation (exact unit keys). No completed effect is rolled back.
