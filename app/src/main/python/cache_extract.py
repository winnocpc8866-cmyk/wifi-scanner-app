# Same logic as the user's CashSpeedTest.py, run inside the app via yt-dlp.
import json
import os

import yt_dlp

# No cookies: yt-dlp's mobile clients avoid the web bot-check (they cannot take cookies).
YT_PLAYER_CLIENTS = [
    ["android_vr"],
    ["ios"],
    ["android"],
    ["tv"],
    ["mweb"],
    None,
]

# With the app's YouTube login cookies: yt-dlp only accepts cookies on these clients.
# Note: tv/web clients need a JavaScript runtime for the player challenge, which the
# Chaquopy build may not have; the error text in the app will show that.
YT_COOKIE_CLIENTS = [
    ["tv"],
    ["tv_downgraded"],
    ["web_safari"],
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


def get_video(link, cookie_file=""):
    """YouTube: same as CashSpeedTest.py get_video(), but tries several player clients.
    cookie_file: optional Netscape cookies.txt from the app's YouTube login.
    Returns JSON {"url": best googlevideo format URL, "headers": its http_headers}
    or "ERR:<message>"."""
    use_cookies = bool(cookie_file) and os.path.isfile(cookie_file)
    client_list = YT_COOKIE_CLIENTS if use_cookies else YT_PLAYER_CLIENTS
    errors = []
    for clients in client_list:
        opts = {
            "quiet": True,
            "no_warnings": True,
            # "all" never fails on format selection; we pick the googlevideo format ourselves.
            "format": "all",
        }
        if clients:
            opts["extractor_args"] = {"youtube": {"player_client": clients}}
        if use_cookies:
            opts["cookiefile"] = cookie_file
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
