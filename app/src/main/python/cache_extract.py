# Same logic as the user's CashSpeedTest.py, run inside the app via yt-dlp.
import json

import yt_dlp

# YouTube player clients tried in order. The default (web) client often answers
# "Sign in to confirm you're not a bot", so the mobile/TV clients go first.
# None = yt-dlp default, kept as the last resort.
YT_PLAYER_CLIENTS = [
    ["android_vr"],
    ["ios"],
    ["android"],
    ["tv"],
    ["mweb"],
    None,
]


def _best_googlevideo_format(info):
    formats = [
        f for f in (info or {}).get("formats", [])
        if f.get("protocol") in ("https", "http")
        and "googlevideo.com" in f.get("url", "")
    ]
    if not formats:
        return None
    return max(formats, key=lambda f: f.get("filesize")
               or f.get("filesize_approx") or 0)


def get_video(link):
    """YouTube: same as CashSpeedTest.py get_video(), but tries several player clients.
    Returns JSON {"url": best googlevideo format URL, "headers": its http_headers}
    or "ERR:<message>"."""
    errors = []
    for clients in YT_PLAYER_CLIENTS:
        opts = {"quiet": True, "no_warnings": True}
        if clients:
            opts["extractor_args"] = {"youtube": {"player_client": clients}}
        label = clients[0] if clients else "default"
        try:
            with yt_dlp.YoutubeDL(opts) as ydl:
                info = ydl.extract_info(link, download=False)
            best = _best_googlevideo_format(info)
            if best and best.get("url"):
                return json.dumps({"url": best["url"],
                                   "headers": best.get("http_headers", {})})
            errors.append(label + ": no googlevideo format")
        except Exception as e:
            errors.append(label + ": " + str(e).split("\n")[0][:90])
    return "ERR:" + " | ".join(errors)[:400]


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
