"""Profil TikTok et ses vidéos page par page, via les extracteurs de yt-dlp.

Sans connexion : profils publics. Avec la session TikTok de l'utilisateur (fichier de cookies privé de l'app),
aussi les comptes réservés aux abonnés ou aux adultes qu'il peut voir dans TikTok.
"""
import json
import re
import threading
import time

from yt_dlp import YoutubeDL
from yt_dlp.utils import traverse_obj

_ydl = None
_cookies = None
_lock = threading.Lock()


def _ie(cookies=None):
    """Un client par session : recréé quand on se connecte ou se déconnecte."""
    global _ydl, _cookies
    cookies = cookies or None
    with _lock:
        return _client(cookies)


def _client(cookies):
    global _ydl, _cookies
    if _ydl is None or cookies != _cookies:
        if _ydl is not None:
            _ydl.close()
        options = {"quiet": True, "no_warnings": True, "socket_timeout": 10, "cachedir": False}
        if cookies:
            options["cookiefile"] = cookies
        _ydl = YoutubeDL(options)
        _cookies = cookies
    return _ydl.get_info_extractor("TikTokUser")


def _int(value):
    try:
        return int(value)
    except (TypeError, ValueError):
        return None


def profile(name, cookies=None):
    """Fiche du compte : nom, photo, bio, compteurs et secUid (clé des pages de vidéos)."""
    ie = _ie(cookies)
    page = ie._download_webpage(
        ie._UPLOADER_URL_FORMAT % name, name, fatal=False, impersonate=True,
        headers=ie._generate_blockbuster_headers()) or ""
    detail = traverse_obj(ie._get_universal_data(page, name), ("webapp.user-detail", {dict})) or {}
    user = traverse_obj(detail, ("userInfo", "user", {dict})) or {}
    stats = traverse_obj(detail, ("userInfo", ("statsV2", "stats"), {dict}, any)) or {}
    sec_uid = user.get("secUid") or None
    if not sec_uid:
        try:
            sec_uid = ie._extract_sec_uid_from_embed(name)
        except Exception:
            sec_uid = None
    return json.dumps({
        "name": user.get("uniqueId") or name,
        "title": user.get("nickname"),
        "avatar": user.get("avatarLarger") or user.get("avatarMedium") or user.get("avatarThumb"),
        "bio": user.get("signature"),
        "verified": bool(user.get("verified")),
        "private": bool(user.get("privateAccount")),
        "following": _int(stats.get("followingCount")),
        "followers": _int(stats.get("followerCount")),
        "likes": _int(stats.get("heartCount") or stats.get("heart")),
        "videos": _int(stats.get("videoCount")),
        "secUid": sec_uid,
        "status": detail.get("statusCode"),
    })


def thumb(url, cookies=None):
    """Miniature, texte et vues d'une vidéo seule (secours de la grille quand la liste n'en avait pas)."""
    _ie(cookies)
    info = _ydl.extract_info(url, download=False, process=False) or {}
    cover = info.get("thumbnail") or traverse_obj(info, ("thumbnails", lambda _, t: t.get("id") == "cover", "url", any)) \
        or traverse_obj(info, ("thumbnails", -1, "url"))
    return json.dumps({"cover": cover, "text": info.get("description") or info.get("title"), "views": _int(info.get("view_count"))})


def videos(sec_uid, name, cursor=0, cookies=None):
    """Une page de vidéos (≈15), de la plus récente à la plus ancienne. cursor=0 : depuis maintenant."""
    ie = _ie(cookies)
    cursor = int(cursor) or int(time.time() * 1000)
    response = ie._download_json(ie._API_BASE_URL, name, query=ie._build_web_query(sec_uid, cursor), fatal=False) or {}
    items = []
    for video in traverse_obj(response, ("itemList", lambda _, v: v["id"])):
        if video.get("imagePost"):
            continue
        author = traverse_obj(video, ("author", "uniqueId", {str})) or name
        items.append({
            "id": str(video["id"]),
            "url": f"https://www.tiktok.com/@{author}/video/{video['id']}",
            "cover": traverse_obj(video, ("video", ("cover", "originCover", "dynamicCover"), {str}, any)),
            "views": _int(traverse_obj(video, ("stats", "playCount")) or traverse_obj(video, ("statsV2", "playCount"))),
            "duration": _int(traverse_obj(video, ("video", "duration"))),
            "created": _int(video.get("createTime")),
            "text": video.get("desc") or "",
            "pinned": bool(video.get("isPinnedItem")),
        })
    last = traverse_obj(response, ("itemList", -1, "createTime", {int}))
    following = last * 1000 if last else cursor - 7 * 86_400_000
    more = bool(response.get("hasMorePrevious")) and following > 1472706000000
    return json.dumps({"items": items, "cursor": following, "more": more})
