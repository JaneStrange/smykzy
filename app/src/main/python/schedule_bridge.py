"""new-school-sdk 的 Android 桥接适配层（Chaquopy 调用入口）。

性能策略：
- 登录会话按账号缓存在进程内，跨候选学期/跨次同步复用（一次登录多次取表）；
- 会话失效（取表抛错）时清缓存重登一次再试。
校历：登录成功后顺带从教务系统首页校历面板抓取当前学期开学日期
（形如「2026-2027学年1学期(2026-09-07至2027-01-17)」），失败静默返回空串。
"""

import json
import re
import time
from copy import deepcopy

from school_sdk import SchoolClient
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


def get_user(account: str, password: str):
    """登录并返回用户会话（进程内缓存，避免每个候选学期都重新登录）。"""
    user = _USER_CACHE.get(account)
    if user is None:
        school = SchoolClient(
            HOST,
            port=PORT,
            ssl=USE_SSL,
            exist_verify=False,
            timeout=20,
            url_endpoints=URL_ENDPOINTS,
        )
        user = school.user_login(account.strip(), password)
        _USER_CACHE[account] = user
    return user


def invalidate_user(account: str):
    _USER_CACHE.pop(account, None)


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


def fetch_schedule(account: str, password: str, year: int, term: int, want_term_start: bool = False) -> str:
    """登录并返回归一化课表 JSON；want_term_start 时附带校历开学日期（term_start 字段）。"""
    if not account or not password:
        raise ValueError("账号和密码不能为空")

    # 先确认网络真的能到教务系统：连 DNS/端口都通不过时直接报网络问题，
    # 不要让它伪装成「账号或密码错误」把本地凭据清掉
    _probe_network()

    user = get_user(account, password)
    try:
        schedule = user.get_schedule(
            year=int(year),
            term=int(term),
            schedule_time=SCHEDULE_TIME,
        )
    except Exception:
        # 第一次失败多半是会话过期：清缓存重登一次再试，不要在这里就判密码错
        # （SDK 的登录页判定很宽松，瞬时失败会被误判成密码不正确，进而把用户踢出去）
        invalidate_user(account)
        user = get_user(account, password)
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
