# Facebook CDN stream extractor for the app's cache speed test (same idea as the user's GGC-CASH.py).
import yt_dlp


def get_stream_url(platform="facebook"):
    """Returns a direct Facebook video URL via yt-dlp, or "ERR:<message>"."""
    ydl_opts = {
        'quiet': True,
        'no_warnings': True,
        'format': 'best',
    }
    target_url = "https://www.facebook.com/watch/?v=10153231379946729"
    try:
        with yt_dlp.YoutubeDL(ydl_opts) as ydl:
            return ydl.extract_info(target_url, download=False).get('url') or ""
    except Exception as e:
        return "ERR:" + str(e)[:240]
