# 27. No background check of a refund

2026-12-28. Accepted.

`DidNotLand` can be proven only for about a minute, starting one to two minutes after signing, and the app asks only
while it is on screen. A WorkManager job for the time in between was considered.

**What would be gained.** Only that proof, and repeating the same signed bytes while they can still land. A refund that
landed is found whenever the app is opened again: the status request searches the node's history.

**What it costs.** WorkManager (2.12.0 is the stable release, Apache 2.0) declares `WAKE_LOCK`, `ACCESS_NETWORK_STATE`,
`RECEIVE_BOOT_COMPLETED` and `FOREGROUND_SERVICE`, a start-up provider, services and receivers, two of them exported
behind system permissions (manifest of its main branch). The privacy policy names three permissions: the network, NFC
and the network state. It also adds a second entry into the refund flow, in a process that has no screen and, in debug builds, no
node chosen.

**Why not.** Work has no guaranteed time: Doze and App Standby defer jobs and network access, by far more than the
minute in question, and a late run must claim nothing. So the job would help on an awake phone only, and only saves a
tap there. Without it the outcome stays unknown, which is the safe side: the record remains open, blocks a second
refund, and is settled by the next check or by the person, after a search of the history.

Rejected too: `JobScheduler` directly (fewer additions, the same timing), a foreground service (a notification and
another permission for a minute), keeping the poller running after the app left (a cached process is frozen).

**Limit.** Leaving the app right after signing can leave "Refund not confirmed" for the person to settle, and a send
that was lost is not repeated while the app is away.
