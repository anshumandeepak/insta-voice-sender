"""Instagram calls used by the app.

Each account has its own session file in accounts/<user id>.json.
accounts.json holds the usernames and which account is active.
"""
import json
from pathlib import Path

from instagrapi import Client
from instagrapi.exceptions import DirectThreadNotFound


def _no_prompt(*args, **kwargs):
    raise RuntimeError("Instagram wants a security check. Open Instagram, approve it, then try again.")


def _new_client():
    cl = Client()
    cl.challenge_code_handler = _no_prompt
    cl.change_password_handler = _no_prompt
    return cl


def _read(folder):
    index = Path(folder) / "accounts.json"
    if index.exists():
        return json.loads(index.read_text())
    return {"active": None, "names": {}}


def _write(folder, data):
    (Path(folder) / "accounts.json").write_text(json.dumps(data))


def _session(folder, user_id):
    return Path(folder) / "accounts" / f"{user_id}.json"


def _remember(folder, cl, username=""):
    """Saves a logged-in client and makes it the active account."""
    user_id = str(cl.user_id or "")
    if not user_id:
        raise RuntimeError("Login failed.")
    username = username or cl.username
    if not username:
        try:
            username = cl.account_info().username
        except Exception:
            username = f"Account {user_id}"
    path = _session(folder, user_id)
    path.parent.mkdir(exist_ok=True)
    cl.dump_settings(path)
    data = _read(folder)
    data["names"][user_id] = username
    data["active"] = user_id
    _write(folder, data)
    return f"Signed in as {username}."


def _migrate(folder):
    """Moves the single login of older app versions into the account list."""
    old = Path(folder) / "insta_session.json"
    if not old.exists():
        return
    try:
        cl = _new_client()
        cl.load_settings(old)
        _remember(folder, cl)
    except Exception as e:
        print("Could not move the old login:", e)
        return
    old.unlink()


def _client(folder):
    user_id = _read(folder)["active"]
    if not user_id:
        raise RuntimeError("Log in first.")
    cl = _new_client()
    cl.load_settings(_session(folder, user_id))
    return cl, _session(folder, user_id)


def accounts(folder):
    _migrate(folder)
    data = _read(folder)
    return json.dumps({
        "active": data["active"],
        "list": [{"id": k, "name": v} for k, v in data["names"].items()],
    })


def switch(folder, user_id):
    data = _read(folder)
    data["active"] = user_id
    _write(folder, data)
    return f"Now using {data['names'][user_id]}."


def self_check():
    """Loads the compiled libraries at startup, so a problem shows on screen."""
    from Cryptodome.Cipher import AES
    from Cryptodome.PublicKey import RSA

    AES.new(bytes(32), AES.MODE_GCM, nonce=bytes(12)).encrypt(b"test")
    RSA.generate(1024)
    Client()
    print("self_check ok")


def login(folder, username, password, code):
    cl = _new_client()
    # Reuse the same device details if this account was added before
    for user_id, name in _read(folder)["names"].items():
        if name.lower() == username.lower():
            cl.load_settings(_session(folder, user_id))
    if not cl.login(username, password, verification_code=code):
        raise RuntimeError("Login failed.")
    return _remember(folder, cl, username)


def login_session(folder, session_id):
    """Uses the session created by signing in on instagram.com inside the app."""
    cl = _new_client()
    cl.login_by_sessionid(session_id)
    return _remember(folder, cl)


def import_session(folder, source):
    """Reuses a login saved by the Termux script (insta_session.json)."""
    source = Path(source)
    try:
        cl = _new_client()
        cl.load_settings(source)
        if not cl.user_id:
            raise RuntimeError("That file has no saved login. Choose insta_session.json from Termux.")
        return _remember(folder, cl) + " Now delete insta_session.json from Downloads."
    finally:
        source.unlink(missing_ok=True)


def logout(folder):
    """Removes the active account from this app and moves to the next one."""
    data = _read(folder)
    user_id = data["active"]
    name = data["names"].pop(user_id, "")
    _session(folder, user_id).unlink(missing_ok=True)
    data["active"] = next(iter(data["names"]), None)
    _write(folder, data)
    return f"Removed {name} from this app."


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
