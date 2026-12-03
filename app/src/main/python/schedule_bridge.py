"""new-school-sdk 的 Android 桥接适配层（Chaquopy 调用入口）。

性能策略：
- 登录会话按账号缓存在进程内，跨候选学期/跨次同步复用（一次登录多次取表）；
- 会话失效（取表抛错）时清缓存重登一次再试。
校历：登录成功后顺带从教务系统首页校历面板抓取当前学期开学日期
（形如「2026-2027学年1学期(2026-09-07至2027-01-17)」），失败静默返回空串。
"""

import base64
import json
import re
import time
from copy import deepcopy

import requests
from school_sdk import SchoolClient
from school_sdk.PyRsa import RsaKey
from school_sdk.PyRsa.pyb64 import Base64
from school_sdk.config import URL_ENDPOINT


# 三明医学科技职业学院 · 教学管理信息服务平台（正方 /jwglxt，HTTP + 8003 端口）
HOST = "smykzy.cn"
PORT = 8003
USE_SSL = False
BASE_PATH = "/jwglxt"
BASE = ("https://" if USE_SSL else "http://") + HOST + ":" + str(PORT)

# 首页第五区块即校历面板（jwglxt_index.js: $("#area_five").load("/xtgl/index_cxAreaFive.html")）
# 注意：sdk 的 BASE_URL 只有主机不含 /jwglxt，相对路径会拼错，这里统一用绝对 URL
_CAL_PATHS = (
    BASE + BASE_PATH + "/xtgl/index_cxAreaFive.html",
    BASE + BASE_PATH + "/xtgl/index_cxAreaFive.html?localeKey=zh_CN",
)
# 校历面板标题形如：2026-2027学年1学期(2026-09-07至2027-01-17)
_CAL_RE = re.compile(r"(\d{4})-(\d{4})学年\s*(\d+)\s*学期\s*[（(]\s*(\d{4}-\d{1,2}-\d{1,2})\s*至")

_USER_CACHE = {}


def _prefix_endpoints(value):
    """SDK 默认端点不带 /jwglxt 前缀，本校部署在 /jwglxt 下。"""
    if isinstance(value, dict):
        return {key: _prefix_endpoints(item) for key, item in value.items()}
    if isinstance(value, str) and value.startswith("/"):
        return BASE_PATH + value
    return value


URL_ENDPOINTS = _prefix_endpoints(deepcopy(URL_ENDPOINT))

# 学校作息表（三明医科学院冬季作息 · 生态新城校区：8:30 第一节，40 分钟一节；
# 覆盖到第 12 节只为兜底，缺失会导致 SDK 解析 KeyError）
SCHEDULE_TIME = {
    "1": [8, 30],
    "2": [9, 20],
    "3": [10, 20],
    "4": [11, 10],
    "5": [14, 40],
    "6": [15, 30],
    "7": [16, 30],
    "8": [17, 20],
    "9": [19, 0],
    "10": [19, 50],
    "11": [20, 40],
    "12": [21, 30],
}


# 待提交的验证码会话（account -> session / csrftoken），提交时复用同一会话与 cookie
_PENDING_LOGIN = {}
_PENDING_TTL = 120

# 登录成功后的 cookie 落盘路径（由 App 传入），冷启动可直接复用，避免每次都弹验证码
_SESSION_FILE = None


def set_session_store(path: str):
    global _SESSION_FILE
    _SESSION_FILE = path


def _load_sessions() -> dict:
    if not _SESSION_FILE:
        return {}
    try:
        with open(_SESSION_FILE, "r", encoding="utf-8") as fp:
            data = json.load(fp)
        return data if isinstance(data, dict) else {}
    except Exception:
        return {}


def _write_sessions(data: dict):
    if not _SESSION_FILE:
        return
    try:
        with open(_SESSION_FILE, "w", encoding="utf-8") as fp:
            json.dump(data, fp)
    except Exception:
        pass


def _save_session(account: str, cookies: str):
    data = _load_sessions()
    data[account] = cookies
    _write_sessions(data)


def _drop_session(account: str):
    data = _load_sessions()
    if data.pop(account, None) is not None:
        _write_sessions(data)


def _new_session():
    session = requests.Session()
    session.headers.update({
        "User-Agent": (
            "Mozilla/5.0 (Linux; Android 11) AppleWebKit/537.36 "
            "(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
        ),
        "Accept-Language": "zh-CN,zh;q=0.9",
    })
    return session


def _element_value(html: str, selector: str) -> str:
    try:
        from pyquery import PyQuery as pq

        return (pq(html)(selector).attr("value") or "").strip()
    except Exception:
        return ""


def _tips_text(html: str) -> str:
    """提取教务登录页的错误提示原话。

    正方 V9 的错误提示就挂在 `<p id="tips" class="bg_danger sl_danger">`，
    由 JS 在提交失败后填文案；这里原样取出，不要自己改写成通用话术。
    """
    try:
        from pyquery import PyQuery as pq

        doc = pq(html)
        for selector in ("#tips", ".bg_danger.sl_danger", "#dlktsxx", ".alert-danger"):
            text = " ".join((doc(selector).text() or "").split())
            if text:
                return text
    except Exception:
        pass
    return ""


def _prime_session(session) -> str:
    """打开登录页，取 csrftoken 并让会话持有初始 cookie。"""
    resp = session.get(BASE + BASE_PATH + "/xtgl/login_slogin.html", timeout=20)
    csrf = _element_value(resp.text or "", "#csrftoken")
    if not csrf:
        raise NetworkError("教务登录页没有返回 csrftoken（页面结构可能已变更）")
    return csrf


def _session_authed(html: str) -> bool:
    """登录请求返回的页面里还有账号输入框，就说明没登进去。"""
    return 'id="yhm"' not in (html or "") and 'name="yhm"' not in (html or "")


def _classify_login_failure(html: str, captcha: str):
    # 教务页面 #tips（class="bg_danger sl_danger"）里的文案就是官方提示，原样抛给上层
    tips = _tips_text(html)
    if tips:
        if "验证码" in tips:
            if captcha:
                raise CaptchaError(tips)
            raise CaptchaRequired("登录已失效，教务系统现在要求输入验证码")
        raise LoginRejected(tips)
    if not captcha and ('id="yzm"' in html or "验证码" in html):
        raise CaptchaRequired("登录已失效，教务系统现在要求输入验证码")
    raise LoginRejected("登录被教务系统拒绝，但没有返回具体原因，请稍后重试")


def _post_login(session, account: str, password: str, csrf: str, captcha: str = "") -> bool:
    stamp = int(time.time() * 1000)
    key_resp = session.get(
        BASE + BASE_PATH + "/xtgl/login_getPublicKey.html",
        params={"time": stamp, "_": stamp},
        timeout=20,
    )
    key = key_resp.json()
    rsa = RsaKey()
    b64 = Base64()
    rsa.set_public(b64.b64tohex(key["modulus"]), b64.b64tohex(key["exponent"]))
    data = {
        "csrftoken": csrf,
        "language": "zh_CN",
        "yhm": account,
        "mm": b64.hex2b64(rsa.rsa_encrypt(password)),
    }
    if captcha:
        data["yzm"] = captcha
    resp = session.post(
        BASE + BASE_PATH + "/xtgl/login_slogin.html",
        params={"time": stamp},
        data=data,
        timeout=25,
    )
    html = resp.text or ""
    if _session_authed(html):
        return True
    _classify_login_failure(html, captcha)
    return False


def request_captcha(account: str, password: str) -> str:
    """抓一张图形验证码（base64 PNG）。返回空串表示教务未启用验证码。"""
    _probe_network()
    session = _new_session()
    csrf = _prime_session(session)
    stamp = int(time.time() * 1000)
    resp = session.get(
        BASE + BASE_PATH + "/kaptcha", params={"time": stamp}, timeout=20
    )
    if resp.status_code != 200 or len(resp.content or b"") < 100:
        return ""
    _PENDING_LOGIN.pop(account, None)
    _PENDING_LOGIN[account] = {"session": session, "csrf": csrf, "at": time.time()}
    return base64.b64encode(resp.content).decode("ascii")


def _user_from_cookies(account: str, cookies: str):
    school = SchoolClient(
        HOST,
        port=PORT,
        ssl=USE_SSL,
        exist_verify=False,
        timeout=20,
        url_endpoints=URL_ENDPOINTS,
    )
    return school.user_login_with_cookies(cookies, account=account)


def _login(account: str, password: str, captcha: str = ""):
    if captcha:
        pending = _PENDING_LOGIN.pop(account, None)
        if not pending or time.time() - pending["at"] > _PENDING_TTL:
            raise CaptchaError("验证码已过期，请点击图片刷新后重新输入")
        session, csrf = pending["session"], pending["csrf"]
    else:
        session = _new_session()
        csrf = _prime_session(session)
    _post_login(session, account, password, csrf, captcha)
    cookies = "; ".join("%s=%s" % (c.name, c.value) for c in session.cookies)
    user = _user_from_cookies(account, cookies)
    # 提交成功不等于真的登进去了：再用需要登录的页面复核一次，密码不对绝不放行
    if _probe_login_required(user):
        raise LoginRejected("登录未生效，请核对学号、密码与验证码后重试")
    _save_session(account, cookies)
    return user


def get_user(account: str, password: str, captcha: str = "", force_login: bool = False):
    """登录并返回用户会话。

    默认优先复用进程内会话 / 落盘 cookie（自动更新用）；
    force_login=True 用于「用户手动登录」：必须拿这次输入的密码重新验证，
    绝不能用旧会话把密码错误的登录放进来。
    """
    account = (account or "").strip()
    if not force_login:
        user = _USER_CACHE.get(account)
        if user is not None:
            return user
        if not captcha:
            stored = _load_sessions().get(account)
            if stored:
                cached = _user_from_cookies(account, stored)
                if not _probe_login_required(cached):
                    _USER_CACHE[account] = cached
                    return cached
                _drop_session(account)
    user = _login(account, password, captcha)
    _USER_CACHE[account] = user
    return user


def invalidate_user(account: str):
    account = (account or "").strip()
    _USER_CACHE.pop(account, None)
    _drop_session(account)


def clear_session(account: str):
    """退出登录：进程内会话与落盘 cookie 一起丢，避免旧会话把错误密码放进来。"""
    invalidate_user(account)


def _fetch_term_start(user, year: int, term: int) -> str:
    """Only accept a calendar start that belongs to the requested semester."""
    for url in _CAL_PATHS:
        try:
            resp = user.get(url, timeout=10)
            m = _CAL_RE.search(resp.text or "")
            if m and int(m.group(1)) == int(year) and int(m.group(3)) == int(term):
                return m.group(4)
        except Exception:
            continue
    return ""


# 正方「学生个人信息」页（jwxt 学生信息维护）
_INFO_PATH = BASE_PATH + "/xsxxxggl/xsgrxxwh_cxXsgrxx.html"

# 登录页特征：必须是登录表单本身（账号输入框 / 「用户登录」标题）
# 不能放宽到「请输入用户名」这类泛化词，否则教务偶发的提示页会被误判成密码错误
_LOGIN_PAGE_MARKS = ('id="yhm"', 'name="yhm"', "用户登录")


class AccountError(ValueError):
    """账号或密码不被教务系统接受。"""


class LoginRejected(ValueError):
    """教务登录被拒：消息里就是 #tips 的原话，界面原样展示。

    单独一个类型是为了让客户端不必靠关键词猜——凡是被教务拒绝的登录，
    一律不允许放用户进系统（哪怕课表缓存还在）。
    """


class CaptchaError(ValueError):
    """验证码不被接受（输错或已过期），重取一张即可，不是密码问题。"""


class CaptchaRequired(RuntimeError):
    """教务要求验证码，但本次没有提供（会话失效需要重新登录时会出现）。"""


class NetworkError(RuntimeError):
    """网络层到不了教务系统（域名解析失败 / 端口不通），与账号密码无关。

    校园网（SMYKXY_Student 这类 Portal 网络）未认证时连 DNS 都不通，
    底层只会抛出 urllib3 的 ConnectionError，用户看到的提示无法指导下一步，
    所以这里先自己探一次，把「网络没通」和「密码不对」彻底分开。
    """


def _probe_network():
    import socket

    try:
        socket.getaddrinfo(HOST, PORT, proto=socket.IPPROTO_TCP)
    except OSError:
        raise NetworkError("连不上教务系统：无法解析 smykzy.cn（当前网络可能未认证）")
    try:
        socket.create_connection((HOST, PORT), timeout=8).close()
    except OSError:
        raise NetworkError("连不上教务系统：%s:%s 端口不可达（当前网络可能未认证）" % (HOST, PORT))



def _looks_like_login_page(html: str) -> bool:
    return any(mark in html for mark in _LOGIN_PAGE_MARKS)


def _probe_login_required(user) -> bool:
    """用个人信息页探测当前会话是否已失效；探测失败按「无法判定」处理。"""
    try:
        resp = user.get(
            BASE + _INFO_PATH,
            params={"gnmkdm": "N100801", "layout": "default", "su": getattr(user, "account", "")},
            timeout=15,
        )
    except Exception:
        return False
    status = getattr(resp, "status_code", 0)
    if status in (302, 401, 403):
        return True
    if status != 200:
        return False
    return _looks_like_login_page(resp.text or "")


def _fetch_user_info(user) -> dict:
    """抓取学生个人信息（学院/专业/年级等）；失败静默返回空 dict，不影响课表同步。

    注意：SDK 自带的 Info._parse 把专业写成 #col_zyfx_id，本校实际是 #col_zyh_id，
    因此这里自己请求并解析，同时保留多个候选 id 兜底。
    """
    try:
        resp = user.get(
            BASE + _INFO_PATH,
            params={"gnmkdm": "N100801", "layout": "default", "su": getattr(user, "account", "")},
            timeout=15,
        )
        html = resp.text or ""
    except Exception:
        return {}
    if not html:
        return {}
    if _looks_like_login_page(html):
        # 取课表成功但个人信息页被弹回登录页：会话确实不可用，交给上层提示重新登录
        return {}
    try:
        from pyquery import PyQuery as pq

        doc = pq(html)

        def pick(*ids):
            for element_id in ids:
                text = (doc(f"#{element_id} p").text() or "").strip()
                if text:
                    return text
            return ""

        return {
            "name": (
                doc("#ajaxForm > div > div.panel-heading > div > div:nth-child(2) > div > div > p").text()
                or ""
            ).strip(),
            "major": pick("col_zyh_id", "col_zyfx_id", "col_zy_id"),
            "department": pick("col_jg_id", "col_yx_id", "col_xy_id"),
            "grade": pick("col_njdm_id", "col_nj_id"),
            "class_name": pick("col_bh_id", "col_bj_id"),
        }
    except Exception:
        return {}


def fetch_schedule(
    account: str,
    password: str,
    year: int,
    term: int,
    want_term_start: bool = False,
    captcha: str = "",
    force_login: bool = False,
) -> str:
    """登录并返回归一化课表 JSON；want_term_start 时附带校历开学日期（term_start 字段）。"""
    if not account or not password:
        raise ValueError("账号和密码不能为空")

    # 先确认网络真的能到教务系统：连 DNS/端口都通不过时直接报网络问题，
    # 不要让它伪装成「账号或密码错误」把本地凭据清掉
    _probe_network()

    user = get_user(account, password, captcha, force_login)
    try:
        schedule = user.get_schedule(
            year=int(year),
            term=int(term),
            schedule_time=SCHEDULE_TIME,
        )
    except Exception:
        # 只有会话真的被弹回登录页时才重登；否则（空课表 / 解析失败）保留原始错误
        if not _probe_login_required(user):
            raise
        invalidate_user(account)
        user = get_user(account, password, captcha, force_login)
        try:
            schedule = user.get_schedule(
                year=int(year),
                term=int(term),
                schedule_time=SCHEDULE_TIME,
            )
        except Exception:
            # 重登后仍取不到表，且页面确实被弹回登录页，才判定账号或密码不被接受
            if _probe_login_required(user):
                invalidate_user(account)
                raise AccountError("账号或密码错误，请核对学号与密码后重新登录")
            raise
    if not isinstance(schedule, dict):
        raise RuntimeError("教务系统返回的课表格式无法识别")

    term_start = _fetch_term_start(user, year, term) if want_term_start else ""
    user_info = _fetch_user_info(user)

    return json.dumps(
        {
            "username": schedule.get("username") or account,
            "class_name": user_info.get("class_name") or schedule.get("class_name") or "",
            "name": user_info.get("name") or "",
            "major": user_info.get("major") or "",
            "department": user_info.get("department") or "",
            "grade": user_info.get("grade") or "",
            "year": int(year),
            "term": int(term),
            "term_start": term_start,
            "updated_at": int(time.time() * 1000),
            "courses": schedule.get("course_list", []),
        },
        ensure_ascii=False,
    )
