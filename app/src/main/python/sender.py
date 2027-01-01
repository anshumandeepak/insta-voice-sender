"""Instagram calls used by the app. Each function returns a message for the screen."""
import json
from pathlib import Path

from instagrapi import Client
from instagrapi.exceptions import DirectThreadNotFound


def _no_prompt(*args, **kwargs):
    raise RuntimeError("Instagram wants a security check. Open Instagram, approve it, then try again.")


def _client(folder):
    cl = Client()
    cl.challenge_code_handler = _no_prompt
    cl.change_password_handler = _no_prompt
    session = Path(folder) / "insta_session.json"
    if session.exists():
        cl.load_settings(session)
    return cl, session


def is_logged_in(folder):
    return (Path(folder) / "insta_session.json").exists()


def self_check():
    """Loads the compiled libraries at startup, so a problem shows on screen."""
    from Cryptodome.Cipher import AES
    from Cryptodome.PublicKey import RSA

    AES.new(bytes(32), AES.MODE_GCM, nonce=bytes(12)).encrypt(b"test")
    RSA.generate(1024)
    Client()
    print("self_check ok")


def login(folder, username, password, code):
    cl, session = _client(folder)
    if not cl.login(username, password, verification_code=code):
        raise RuntimeError("Login failed.")
    cl.dump_settings(session)
    return "Logged in."


def import_session(folder, source):
    """Reuses a login saved by the Termux script (insta_session.json)."""
    source = Path(source)
    try:
        cl = Client()
        cl.load_settings(source)
        if not cl.user_id:
            raise ValueError("no login inside")
        cl.dump_settings(Path(folder) / "insta_session.json")
    except Exception:
        raise RuntimeError("That file has no saved login. Choose insta_session.json from Termux.")
    finally:
        source.unlink(missing_ok=True)
    return "Login imported. Now delete insta_session.json from Downloads."


def logout(folder):
    (Path(folder) / "insta_session.json").unlink(missing_ok=True)
    return "Logged out of this app."


def groups(folder):
    """Recent group chats, as JSON for the picker on screen."""
    cl, session = _client(folder)
    found = []
    for thread in cl.direct_threads(amount=50):
        if thread.is_group:
            name = thread.thread_title or ", ".join(u.username for u in thread.users)
            found.append({"id": str(thread.id), "name": name})
    cl.dump_settings(session)
    return json.dumps(found)


def send_group(folder, audio, thread_id):
    cl, session = _client(folder)
    cl.direct_send_voice(Path(audio), thread_ids=[int(thread_id)])
    cl.dump_settings(session)
    return "Sent. Check the group."


def send(folder, audio, friend):
    cl, session = _client(folder)
    friend_id = cl.user_id_from_username(friend.strip().lstrip("@"))
    try:
        cl.direct_send_voice(Path(audio), user_ids=[int(friend_id)])
    except DirectThreadNotFound:
        raise RuntimeError("No chat found. Send this friend a text in Instagram first.")
    cl.dump_settings(session)
    return "Sent. Check the chat."
