# Same logic as the user's CashSpeedTest.py (get_stream_url), run inside the app via yt-dlp.
import yt_dlp


def get_stream_url(platform):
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
