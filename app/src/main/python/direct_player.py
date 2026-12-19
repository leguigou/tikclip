"""One TikTok session per clip: anonymous, or with the user's own TikTok cookies if they signed in. No persistent cache."""
import re
from urllib.parse import urlsplit

from yt_dlp import YoutubeDL
from yt_dlp.networking import Request


class Quiet:
    def debug(self, *_): pass
    def warning(self, *_): pass
    def error(self, *_): pass


class Clip:
    def __init__(self, cookies=None):
        options = dict(
            logger=Quiet(), simulate=True, noplaylist=True, cachedir=False,
            socket_timeout=8, retries=0, extractor_retries=0,
            format="best[ext=mp4][height<=1920]/best[ext=mp4]")
        # Session TikTok de l'utilisateur s'il s'est connecté (fichier privé de l'app).
        if cookies:
            options["cookiefile"] = cookies
        self.client = YoutubeDL(options)
        self.response = None
        self.media = None
        self.headers = {}
        self.candidates = []
        self.link = None
        self.refreshed = False
        self.description = ""

    def resolve(self, link):
        if not re.fullmatch(r"https://www\.tiktok\.com/@[\w.-]+/video/[0-9]{15,20}", link):
            return "invalid_link"
        try:
            info = self.client.extract_info(link, download=False)
            url = info.get("url") or ""
            parsed = urlsplit(url)
            if (parsed.scheme != "https" or not parsed.hostname or
                    not parsed.hostname.endswith((".tiktok.com", ".tiktokcdn.com", ".tiktokcdn-eu.com")) or
                    info.get("has_drm") or info.get("id") != link.split("/")[-1]):
                return "unavailable"
            self.link = link
            # Adresse choisie d'abord, puis les autres MP4 (autre serveur TikTok) en secours si l'une est refusée (403).
            self.candidates = [(url, dict(info.get("http_headers") or {}))]
            for f in reversed(info.get("formats") or []):
                other = f.get("url") or ""
                if (other != url and f.get("ext") == "mp4" and f.get("vcodec") != "none" and other.startswith("https://")
                        and (urlsplit(other).hostname or "").endswith((".tiktok.com", ".tiktokcdn.com", ".tiktokcdn-eu.com"))):
                    self.candidates.append((other, dict(f.get("http_headers") or info.get("http_headers") or {})))
            self.media, self.headers = self.candidates.pop(0)
            # Légende de la vidéo (avec ses #hashtags) ; pas le titre par défaut « TikTok video #<numéro> ».
            self.description = str(info.get("description") or "")[:2200]
            return "ok"
        except Exception as exc:
            return failure(exc)

    def text(self):
        return self.description

    def open(self, offset):
        result = self._open(offset)
        # 403 / 410 : l'adresse a expiré ou ce serveur refuse ; autre version de la vidéo, puis nouvelle résolution du lien.
        while result in ("http_403", "http_410", "http_404"):
            if self.candidates:
                self.media, self.headers = self.candidates.pop(0)
            elif not self.refreshed and self.link:
                self.refreshed = True
                if self.resolve(self.link) != "ok":
                    return result
            else:
                return result
            result = self._open(offset)
        return result

    def _open(self, offset):
        self.close()
        try:
            headers = dict(self.headers)
            if offset:
                headers["Range"] = f"bytes={offset}-"
            self.response = self.client.urlopen(Request(self.media, headers=headers))
            r = self.response
            if r.status not in (200, 206):
                return f"http_{r.status}"
            if offset or r.status == 206:
                match = re.fullmatch(r"bytes (\d+)-(\d+)/(\d+|\*)", r.headers.get("Content-Range", ""))
                if not match or int(match[1]) != offset or r.status != 206:
                    return "range_unavailable"
            if not r.headers.get_content_type().startswith(("video/", "application/octet-stream")):
                return "not_video"
            return str(int(r.headers.get("Content-Length", "-1")))
        except Exception as exc:
            return failure(exc)

    def read(self, length):
        return self.response.read(length)

    def close(self):
        if self.response is not None:
            self.response.close()
            self.response = None

    def release(self):
        try:
            self.close()
        finally:
            self.client.close()


def failure(exc):
    status = getattr(exc, "status", None)
    if isinstance(status, int):
        return f"http_{status}"
    return type(exc).__name__
