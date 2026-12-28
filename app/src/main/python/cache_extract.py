# Same logic as the user's CashSpeedTest.py, run inside the app via yt-dlp.
import json

import yt_dlp


def get_video(link):
    """YouTube: same as CashSpeedTest.py get_video().
    Returns JSON {"url": best googlevideo format URL, "headers": its http_headers}
    or "ERR:<message>"."""
    try:
        with yt_dlp.YoutubeDL({"quiet": True, "no_warnings": True}) as ydl:
            info = ydl.extract_info(link, download=False)
        formats = [
            f for f in info.get("formats", [])
            if f.get("protocol") in ("https", "http")
            and "googlevideo.com" in f.get("url", "")
        ]
        if not formats:
            return "ERR:ভিডিও URL পাওয়া যায়নি। yt-dlp আপডেট করুন।"
        best = max(formats, key=lambda f: f.get("filesize")
                   or f.get("filesize_approx") or 0)
        return json.dumps({"url": best["url"], "headers": best.get("http_headers", {})})
    except Exception as e:
        return "ERR:" + str(e)[:240]


def get_stream_url(platform):
    """Facebook (and legacy) single stream URL."""
    ydl_opts = {
        'quiet': True,
        'no_warnings': True,
    }
    if platform == "youtube":
        ydl_opts['format'] = 'bestvideo[ext=mp4]/bestvideo/best'
        ydl_opts['extractor_args'] = {'youtube': {'player_client': ['ios', 'android']}}
        target_url = "https://www.youtube.com/watch?v=LXb3EKWsInQ"
    else:
        ydl_opts['format'] = 'best'
        target_url = "https://www.facebook.com/watch/?v=10153231379946729"

    try:
        with yt_dlp.YoutubeDL(ydl_opts) as ydl:
            return ydl.extract_info(target_url, download=False).get('url') or ""
    except Exception as e:
        return "ERR:" + str(e)[:240]
