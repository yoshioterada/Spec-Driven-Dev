#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)

usage() {
  cat <<'EOF'
Usage: replay-dlq.sh --topic <topic> --subscription <subscription> [options]

Replays or inspects messages from a Service Bus topic subscription dead-letter queue.

Options:
  --topic <name>             Topic name (required)
  --subscription <name>      Subscription name (required)
  --connection-string <str>  SAS connection string (defaults to $AZURE_SERVICEBUS_CONNECTION_STRING)
  --max <n>                  Maximum messages to process (default: 50)
  --dry-run                  Do not requeue messages; leave them in the DLQ after inspection
  --peek                     Only peek messages (no receive/settle)
  --verbose                  Print message bodies and application properties
  --help                     Show this message

Requirements:
  - Python 3.9+
  - azure-servicebus python package (install via `python3 -m pip install --user azure-servicebus`)
EOF
}

if [[ $# -eq 0 ]]; then
  usage
  exit 1
fi

TOPIC=""
SUBSCRIPTION=""
CONNECTION_STRING=${AZURE_SERVICEBUS_CONNECTION_STRING:-}
MAX_MESSAGES=50
DRY_RUN=false
PEEK_ONLY=false
VERBOSE=false

while [[ $# -gt 0 ]]; do
  case "$1" in
    --topic)
      TOPIC="$2"
      shift 2
      ;;
    --subscription)
      SUBSCRIPTION="$2"
      shift 2
      ;;
    --connection-string)
      CONNECTION_STRING="$2"
      shift 2
      ;;
    --max)
      MAX_MESSAGES="$2"
      shift 2
      ;;
    --dry-run)
      DRY_RUN=true
      shift
      ;;
    --peek)
      PEEK_ONLY=true
      shift
      ;;
    --verbose)
      VERBOSE=true
      shift
      ;;
    --help)
      usage
      exit 0
      ;;
    *)
      echo "Unknown option: $1" >&2
      usage
      exit 1
      ;;
  esac
done

if [[ -z "$TOPIC" || -z "$SUBSCRIPTION" ]]; then
  echo "Error: --topic and --subscription are required" >&2
  usage
  exit 1
fi

if [[ -z "$CONNECTION_STRING" ]]; then
  echo "Error: connection string not supplied. Set AZURE_SERVICEBUS_CONNECTION_STRING or pass --connection-string" >&2
  exit 1
fi

if ! python3 -c "import azure.servicebus" 2>/dev/null; then
  echo "Missing dependency: azure-servicebus. Install with 'python3 -m pip install --user azure-servicebus'" >&2
  exit 1
fi

export PYTHONUNBUFFERED=1
python3 - <<'PY' "$CONNECTION_STRING" "$TOPIC" "$SUBSCRIPTION" "$MAX_MESSAGES" "$DRY_RUN" "$PEEK_ONLY" "$VERBOSE"
import json
import sys
from datetime import datetime, timezone

from azure.servicebus import ServiceBusClient, ServiceBusMessage, ServiceBusSubQueue

connection_string, topic, subscription, max_messages, dry_run, peek_only, verbose = sys.argv[1:8]
max_messages = int(max_messages)
dry_run = dry_run.lower() == "true"
peek_only = peek_only.lower() == "true"
verbose = verbose.lower() == "true"

client = ServiceBusClient.from_connection_string(connection_string)

def _format_message(message):
    body = b"".join([bytes(b) for b in message.body])
    application_properties = message.application_properties or {}
    system_properties = {
        "message_id": message.message_id,
        "correlation_id": message.correlation_id,
        "subject": message.subject,
        "enqueued_time": message.enqueued_time_utc.isoformat() if message.enqueued_time_utc else None,
        "dead_letter_error_description": getattr(message, "dead_letter_error_description", None),
        "dead_letter_reason": getattr(message, "dead_letter_reason", None),
    }
    payload = {
        "system_properties": system_properties,
        "application_properties": {k: v.decode() if isinstance(v, bytes) else v for k, v in application_properties.items()},
    }
    try:
        payload["body"] = body.decode()
    except UnicodeDecodeError:
        payload["body"] = body.hex()
    return payload

processed = 0
with client:
    receiver = client.get_subscription_receiver(
        topic_name=topic,
        subscription_name=subscription,
        sub_queue=ServiceBusSubQueue.DEAD_LETTER,
        max_wait_time=5,
    )
    if peek_only:
        messages = receiver.peek_messages(max_message_count=max_messages)
        print(f"Peeked {len(messages)} messages from DLQ {topic}/{subscription}")
        if verbose:
            for idx, message in enumerate(messages, start=1):
                payload = _format_message(message)
                print(f"--- Message {idx} ---")
                print(json.dumps(payload, indent=2, default=str))
        sys.exit(0)

    sender = client.get_topic_sender(topic_name=topic)
    with receiver, sender:
        while processed < max_messages:
            batch = receiver.receive_messages(max_message_count=min(10, max_messages - processed))
            if not batch:
                break
            for message in batch:
                processed += 1
                payload = _format_message(message)
                if verbose:
                    print(f"--- Message {processed} ---")
                    print(json.dumps(payload, indent=2, default=str))
                if dry_run:
                    receiver.abandon_message(message)
                    continue
                outbound = ServiceBusMessage(
                    body=payload.get("body", ""),
                    correlation_id=message.correlation_id,
                    subject=message.subject,
                    content_type=message.content_type,
                    session_id=message.session_id,
                )
                if message.application_properties:
                    outbound.application_properties = message.application_properties
                sender.send_messages(outbound)
                receiver.complete_message(message)
        print(f"Processed {processed} message(s) from DLQ {topic}/{subscription}. Dry run={dry_run}")
PY
