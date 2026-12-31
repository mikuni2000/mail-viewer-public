import base64
import gzip
import json
import os
import re
import boto3

sns = boto3.client("sns")
# cloudflared のバナー枠内（"|  https://xxx.trycloudflare.com  |"）の1行のみを対象にする
URL_PATTERN = re.compile(r"\|\s+(https://[a-zA-Z0-9-]+\.trycloudflare\.com)\s+\|")
AUTO_STOP_PATTERN = re.compile(r"Auto-stopping container after (\d+)s")
_sent_url_streams = set()
_sent_stop_streams = set()


def handler(event, context):
    compressed = base64.b64decode(event["awslogs"]["data"])
    payload = json.loads(gzip.decompress(compressed))

    log_stream = payload.get("logStream", "")
    topic_arn = os.environ["SNS_TOPIC_ARN"]

    urls = []
    auto_stop_seconds = None
    for log_event in payload.get("logEvents", []):
        msg = log_event.get("message", "")
        url_match = URL_PATTERN.search(msg)
        if url_match:
            url = url_match.group(1)
            if url not in urls:
                urls.append(url)
        stop_match = AUTO_STOP_PATTERN.search(msg)
        if stop_match:
            auto_stop_seconds = int(stop_match.group(1))

    sent_results = []

    if urls and not (log_stream and log_stream in _sent_url_streams):
        sns.publish(
            TopicArn=topic_arn,
            Subject="[mail-viewer] Quick Tunnel URL",
            Message="mail-viewer Quick Tunnel URL:\n\n" + "\n".join(urls),
        )
        if log_stream:
            _sent_url_streams.add(log_stream)
        sent_results.append("url")

    if auto_stop_seconds is not None and not (log_stream and log_stream in _sent_stop_streams):
        hours = auto_stop_seconds / 3600
        duration_label = f"{int(hours)}時間" if auto_stop_seconds % 3600 == 0 else f"{auto_stop_seconds}秒"
        sns.publish(
            TopicArn=topic_arn,
            Subject="[mail-viewer] Auto-stopped",
            Message=f"mail-viewer は起動から {duration_label} 経過したため自動終了しました。",
        )
        if log_stream:
            _sent_stop_streams.add(log_stream)
        sent_results.append("auto_stop")

    if not sent_results:
        return {"status": "no_action"}
    return {"status": "sent", "types": sent_results, "urls": urls}
