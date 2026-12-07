import json
import os
from collections import deque
from contextlib import closing
from http.client import HTTPException as UpstreamHttpError, HTTPSConnection
from pathlib import Path
from secrets import compare_digest
from threading import Lock
from time import monotonic

from dotenv import load_dotenv
from fastapi import FastAPI, HTTPException, Request
from pydantic import AwareDatetime, BaseModel, ConfigDict, Field

SERVER_DIR = Path(__file__).resolve().parent
load_dotenv(SERVER_DIR.parent / ".env")

OPENAI_KEY = os.getenv("OPENAI_API_KEY", "").strip()
RELAY_TOKEN = os.getenv("VOICEDAY_RELAY_TOKEN", "").strip()
CAPTURE_INSTRUCTIONS = (SERVER_DIR / "capture_instructions.txt").read_text(encoding="utf-8")
CAPTURE_SCHEMA = json.loads((SERVER_DIR / "capture_schema.json").read_text(encoding="utf-8"))
MAX_REQUESTS_PER_MINUTE = 30
request_times: deque[float] = deque()
request_lock = Lock()

app = FastAPI(docs_url=None, redoc_url=None, openapi_url=None)


class Clarification(BaseModel):
    model_config = ConfigDict(extra="forbid")

    question: str = Field(min_length=1, max_length=400)
    answer: str = Field(min_length=1, max_length=4000)


class CaptureRequest(BaseModel):
    model_config = ConfigDict(extra="forbid")

    transcript: str = Field(min_length=1, max_length=4000)
    local_time: AwareDatetime
    time_zone: str = Field(min_length=1, max_length=100)
    clarifications: list[Clarification] = Field(max_length=3)


@app.post("/capture")
def capture(body: CaptureRequest, request: Request) -> dict:
    if RELAY_TOKEN:
        expected = f"Bearer {RELAY_TOKEN}".encode()
        supplied = request.headers.get("authorization", "").encode()
        if not compare_digest(supplied, expected):
            raise HTTPException(401, "VoiceDay capture access denied.")
    elif request.client is None or request.client.host not in {"127.0.0.1", "::1"}:
        raise HTTPException(403, "VoiceDay capture access denied.")

    if not OPENAI_KEY:
        raise HTTPException(503, "VoiceDay capture is unavailable.")
    limit_requests()
    return openai_plan(body)


def limit_requests():
    with request_lock:
        now = monotonic()
        while request_times and request_times[0] <= now - 60:
            request_times.popleft()
        if len(request_times) >= MAX_REQUESTS_PER_MINUTE:
            raise HTTPException(429, "VoiceDay capture reached its request limit.")
        request_times.append(now)


def openai_plan(body: CaptureRequest) -> dict:
    payload = {
        "model": "gpt-5-mini",
        "store": False,
        "max_output_tokens": 2500,
        "reasoning": {"effort": "minimal"},
        "instructions": CAPTURE_INSTRUCTIONS,
        "input": body.model_dump_json(),
        "text": {"format": {
            "type": "json_schema",
            "name": "voiceday_capture",
            "strict": True,
            "schema": CAPTURE_SCHEMA,
        }},
    }
    try:
        with closing(HTTPSConnection("api.openai.com", timeout=25)) as connection:
            connection.request("POST", "/v1/responses", json.dumps(payload), {
                "Authorization": f"Bearer {OPENAI_KEY}",
                "Content-Type": "application/json",
            })
            response = connection.getresponse()
            if response.status == 429:
                raise HTTPException(429, "VoiceDay capture reached its request limit.")
            if response.status != 200:
                raise HTTPException(502, "VoiceDay capture could not process the request.")
            return read_plan(json.load(response))
    except TimeoutError:
        raise HTTPException(504, "VoiceDay capture timed out.") from None
    except (OSError, UpstreamHttpError, TypeError, ValueError, KeyError, AttributeError):
        raise HTTPException(502, "VoiceDay capture could not process the request.") from None


def read_plan(response: dict) -> dict:
    if response.get("status") != "completed":
        return capture_message("OpenAI didn’t finish the request. Try again.")
    text = []
    for item in response["output"]:
        if item.get("type") != "message":
            continue
        for part in item["content"]:
            if part.get("type") == "refusal":
                return capture_message("OpenAI couldn’t help with that request.")
            if part.get("type") == "output_text":
                text.append(part["text"])
    plan = json.loads("".join(text))
    if not isinstance(plan, dict):
        raise ValueError("Invalid capture plan")
    return plan


def capture_message(message: str) -> dict:
    return {"actions": [], "question": None, "choices": [], "message": message}
