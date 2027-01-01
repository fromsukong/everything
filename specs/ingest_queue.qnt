// Idempotent client outbox -> Worker ingest state machine.
// Guarantees:
// 1. Retrying an event with the same idempotencyKey never duplicates it in `accepted`.
// 2. Every accepted event remains in `accepted` (no lost writes).
module ingest_queue {
  type Key = str

  val KEYS: Set[Key] = Set("k1", "k2", "k3")

  var pending: Set[Key]
  var accepted: Set[Key]
  var acceptedLog: List[Key]

  action init = all {
    pending' = Set(),
    accepted' = Set(),
    acceptedLog' = List(),
  }

  action enqueue(k: Key): bool = all {
    pending' = pending.union(Set(k)),
    accepted' = accepted,
    acceptedLog' = acceptedLog,
  }

  action uploadOk(k: Key): bool = all {
    k.in(pending),
    pending' = pending.exclude(Set(k)),
    if (k.in(accepted)) all {
      accepted' = accepted,
      acceptedLog' = acceptedLog,
    } else all {
      accepted' = accepted.union(Set(k)),
      acceptedLog' = acceptedLog.append(k),
    },
  }

  action uploadTimeout(k: Key): bool = all {
    k.in(pending),
    // Server may have committed before the client saw the timeout.
    // On retry, the key stays in pending and must deduplicate server-side.
    pending' = pending,
    if (k.in(accepted)) all {
      accepted' = accepted,
      acceptedLog' = acceptedLog,
    } else all {
      accepted' = accepted.union(Set(k)),
      acceptedLog' = acceptedLog.append(k),
    },
  }

  action step = {
    nondet k = oneOf(KEYS)
    any {
      enqueue(k),
      uploadOk(k),
      uploadTimeout(k),
    }
  }

  val noDuplicates: bool = acceptedLog.length() == accepted.size()
  val logMatchesSet: bool = acceptedLog.foldl(Set(), (acc, k) => acc.union(Set(k))) == accepted
}
