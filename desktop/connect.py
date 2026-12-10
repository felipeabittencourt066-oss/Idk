"""Nexus Connect v1. WSS autenticado e áudio exclusivamente DTLS-SRTP."""
import asyncio
import base64
import hmac
import json
import re
import secrets
import ssl
import tempfile
import threading
import time
import uuid
from datetime import datetime, timedelta, timezone
from pathlib import Path


def tls_identity(vault, directory):
    from cryptography import x509
    from cryptography.hazmat.primitives import hashes, serialization
    from cryptography.hazmat.primitives.asymmetric import ec
    from cryptography.x509.oid import NameOID
    if not vault.has("connect_tls"):
        key = ec.generate_private_key(ec.SECP256R1())
        name = x509.Name([x509.NameAttribute(NameOID.COMMON_NAME, "Nexus Connect")])
        now = datetime.now(timezone.utc)
        cert = (x509.CertificateBuilder().subject_name(name).issuer_name(name)
                .public_key(key.public_key()).serial_number(x509.random_serial_number())
                .not_valid_before(now-timedelta(minutes=5)).not_valid_after(now+timedelta(days=365))
                .sign(key, hashes.SHA256()))
        vault.set("connect_tls", json.dumps({
            "cert": cert.public_bytes(serialization.Encoding.PEM).decode(),
            "key": key.private_bytes(serialization.Encoding.PEM, serialization.PrivateFormat.PKCS8,
                                      serialization.NoEncryption()).decode()}))
    saved = json.loads(vault.get("connect_tls"))
    directory = Path(directory)
    directory.mkdir(parents=True, exist_ok=True)
    context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    context.minimum_version = ssl.TLSVersion.TLSv1_2
    # OpenSSL exige caminhos. Os PEM são removidos assim que o contexto é carregado.
    with tempfile.TemporaryDirectory(dir=directory) as temporary:
        certfile, keyfile = Path(temporary)/"cert.pem", Path(temporary)/"key.pem"
        certfile.write_text(saved["cert"])
        keyfile.write_text(saved["key"])
        context.load_cert_chain(certfile, keyfile)
    cert = x509.load_pem_x509_certificate(saved["cert"].encode())
    return context, cert.fingerprint(hashes.SHA256()).hex()


class Voice:
    """Adapta o diálogo local existente ao áudio WebRTC, sem microfone do PC."""
    def __init__(self, model, synth):
        from aiortc import AudioStreamTrack
        from av import AudioFrame
        import audioop
        from fractions import Fraction
        from .call_audio import Conversation
        self.loop = asyncio.get_running_loop()
        self.samples = bytearray()
        owner = self

        class Output(AudioStreamTrack):
            async def recv(self):
                if not hasattr(self, "started"):
                    self.started, self.timestamp = time.monotonic(), 0
                await asyncio.sleep(max(0, self.started+self.timestamp/8000-time.monotonic()))
                data = bytes(owner.samples[:160])
                del owner.samples[:160]
                data = data.ljust(160,b"\xff")
                frame = AudioFrame(format="s16", layout="mono", samples=160)
                frame.planes[0].update(audioop.ulaw2lin(data,2))
                frame.sample_rate, frame.pts, frame.time_base = 8000, self.timestamp, Fraction(1,8000)
                self.timestamp += 160
                return frame

        self.track = Output()
        self.dialogue = Conversation(self, "connect", None, model, synth)
        self.dialogue.answered = True
        self.dialogue.enqueue("initial","Estou ouvindo. Como posso ajudar?")
        self.thread = threading.Thread(target=self.work, daemon=True)
        self.thread.start()

    def work(self):
        try:
            self.dialogue.worker()
        except Exception:
            self.close()

    def send(self, raw):
        message = json.loads(raw)
        def deliver():
            if self.dialogue.closed.is_set():
                return
            if message["event"] == "clear":
                self.samples.clear()
            elif message["event"] == "media":
                self.samples.extend(base64.b64decode(message["media"]["payload"]))
                del self.samples[:-16000]  # limite de dois segundos
        self.loop.call_soon_threadsafe(deliver)

    def close(self):
        self.dialogue.closed.set()
        self.track.stop()

    async def receive(self, track):
        import audioop
        from av import AudioResampler
        resampler = AudioResampler(format="s16",layout="mono",rate=8000)
        try:
            while not self.dialogue.closed.is_set():
                for frame in resampler.resample(await track.recv()):
                    pcm = frame.to_ndarray().tobytes()
                    self.dialogue.receive(base64.b64encode(audioop.lin2ulaw(pcm,2)).decode())
        finally:
            self.close()


class Server:
    def __init__(self, vault, model, synth, incoming, notice):
        self.vault, self.model, self.synth = vault, model, synth
        self.incoming, self.notice = incoming, notice
        self.loop = None
        self.thread = None
        self.ws = None
        self.call = None
        self.runner = None
        self.ready = threading.Event()
        self.stopping = threading.Event()
        self.chat_lock = threading.Lock()
        self.chat_task = None

    async def emit(self, kind, **data):
        if self.ws and not self.ws.closed:
            await self.ws.send_json(dict(v=1,type=kind,**data))

    async def finish(self, reason="ended"):
        call, self.call = self.call, None
        if not call:
            return
        timer = call.get("timer")
        if timer and timer is not asyncio.current_task():
            timer.cancel()
        if call.get("voice"):
            call["voice"].close()
        for task in call.get("tasks",[]):
            task.cancel()
        await asyncio.gather(*call.get("tasks",[]),return_exceptions=True)
        if call.get("pc"):
            await call["pc"].close()
        await self.emit("ended",call_id=call["id"],reason=reason)

    async def ring(self, direction):
        if self.chat_lock.locked() or (self.chat_task and not self.chat_task.done()):
            raise ValueError("busy")
        if self.call:
            raise ValueError("busy")
        if not self.ws or self.ws.closed:
            raise ValueError("offline")
        self.call = dict(id=uuid.uuid4().hex,state="ringing",direction=direction,tasks=[])
        ident = self.call["id"]
        async def expiry():
            await asyncio.sleep(45)
            if self.call and self.call["id"]==ident and self.call["state"]!="active":
                await self.finish("timeout")
        self.call["timer"] = asyncio.create_task(expiry())
        await self.emit("ringing",call_id=ident,direction=direction)
        if direction=="mobile":
            self.incoming(ident)

    async def accept(self, ident):
        if not self.call or self.call["id"]!=ident or self.call["state"]!="ringing":
            raise ValueError("invalid_state")
        self.call["state"]="negotiating"
        await self.emit("accepted",call_id=ident)

    async def offer(self, message):
        from aiortc import RTCPeerConnection, RTCConfiguration, RTCSessionDescription
        call = self.call
        if call["state"]!="negotiating" or call.get("pc"):
            raise ValueError("invalid_state")
        sdp = message.get("sdp","")
        if not isinstance(sdp,str) or len(sdp)>60000 or "a=fingerprint:sha-256 " not in sdp:
            raise ValueError("invalid_sdp")
        if "m=video " in sdp or "m=application " in sdp:
            raise ValueError("audio_only")
        pc = call["pc"] = RTCPeerConnection(RTCConfiguration(iceServers=[]))
        voice = call["voice"] = Voice(self.model,self.synth)
        pc.addTrack(voice.track)

        @pc.on("track")
        def on_track(track):
            if track.kind=="audio":
                call["tasks"].append(asyncio.create_task(voice.receive(track)))

        @pc.on("connectionstatechange")
        async def state():
            if self.call is not call:
                return
            if pc.connectionState=="connected":
                call["state"]="active"
                call["timer"].cancel()
                await self.emit("active",call_id=call["id"])
            elif pc.connectionState in ("failed","closed","disconnected"):
                # Não fechar dentro do callback do transporte.
                def close_current():
                    if self.call is call:
                        asyncio.create_task(self.finish("transport_closed"))
                self.loop.call_soon(close_current)
        await pc.setRemoteDescription(RTCSessionDescription(sdp=sdp,type="offer"))
        await pc.setLocalDescription(await pc.createAnswer())
        await self.emit("answer",call_id=call["id"],sdp=pc.localDescription.sdp)

    def _text_answer(self, text, history):
        # Same local model as voice. No tool or PC command dispatch.
        with self.chat_lock:
            messages = [{"role":"system", "content":
                "Você é Nexus, assistente local. Responda em português brasileiro, "
                "de forma breve, respeitosa e adequada à idade do usuário. "
                "Não forneça conteúdo sexual explícito ou instruções perigosas. "
                "Não execute ações nem afirme que executou ações. "
                "Não peça senhas, tokens ou dados privados."}]
            messages.extend(history[-6:])
            messages.append({"role":"user","content":text})
            result = self.model.complete(messages,max_tokens=180,timeout=35)
            answer = str(result.get("content") or "").strip()[:4000]
            if not answer:
                raise ValueError("empty_reply")
            return answer

    async def _text_reply(self, ws, ident, text, history):
        try:
            answer = await asyncio.to_thread(self._text_answer,text,list(history))
            if self.ws is ws and not ws.closed:
                history.extend([{"role":"user","content":text},
                                {"role":"assistant","content":answer}])
                del history[:-6]
                await self.emit("chat_reply",message_id=ident,text=answer)
        except asyncio.CancelledError:
            raise
        except Exception:
            if self.ws is ws and not ws.closed:
                await self.emit("chat_error",message_id=ident,code="model_unavailable")

    async def _text_request(self, ws, message, history):
        ident, text = message.get("message_id"),message.get("text")
        if not isinstance(ident,str) or not re.fullmatch(r"[A-Za-z0-9_-]{1,80}",ident):
            raise ValueError("invalid_message_id")
        if not isinstance(text,str) or not 1 <= len(text.strip()) <= 1000:
            await self.emit("chat_error",message_id=ident,code="invalid_text")
            return
        if self.call or self.chat_lock.locked() or (self.chat_task and not self.chat_task.done()):
            await self.emit("chat_error",message_id=ident,code="busy")
            return
        self.chat_task = asyncio.create_task(self._text_reply(ws,ident,text.strip(),history))

    async def socket(self, request):
        from aiohttp import web, WSMsgType
        expected = self.vault.get("connect_token")
        header = request.headers.get("Authorization","")
        supplied = header[7:] if header.startswith("Bearer ") else ""
        if not request.secure or not expected or not hmac.compare_digest(expected.encode(),supplied.encode()):
            raise web.HTTPUnauthorized()
        if request.headers.get("Origin") or self.ws is not None:
            raise web.HTTPForbidden()
        ws = web.WebSocketResponse(heartbeat=20,max_msg_size=65536,receive_timeout=90)
        self.ws = ws
        try:
            await ws.prepare(request)
        except Exception:
            self.ws = None
            raise
        await self.emit("hello",capabilities=["audio","nontrickle","chat"],protocol=1)
        history = []
        try:
            last, count = time.monotonic(), 0
            async for raw in ws:
                if raw.type != WSMsgType.TEXT:
                    break
                if time.monotonic()-last>=1:
                    last,count=time.monotonic(),0
                count+=1
                if count>15:
                    break
                try:
                    message=json.loads(raw.data)
                    if not isinstance(message,dict) or message.get("v")!=1:
                        raise ValueError("invalid_message")
                    kind=message.get("type")
                    if kind=="ping":
                        await self.emit("pong")
                        continue
                    if kind=="chat":
                        await self._text_request(ws,message,history)
                        continue
                    if kind=="start":
                        await self.ring("mobile")
                        continue
                    if not self.call or message.get("call_id")!=self.call["id"]:
                        raise ValueError("unknown_call")
                    if kind=="accept" and self.call["direction"]=="desktop":
                        await self.accept(self.call["id"])
                    elif kind in ("reject","hangup"):
                        await self.finish(kind)
                    elif kind=="offer":
                        await self.offer(message)
                    else:
                        raise ValueError("invalid_state")
                except (ValueError,TypeError,KeyError):
                    await self.emit("error",code="invalid_request")
                except Exception:
                    await self.finish("negotiation_failed")
        finally:
            if self.chat_task and not self.chat_task.done():
                self.chat_task.cancel()
                await asyncio.gather(self.chat_task,return_exceptions=True)
            history.clear()
            await self.finish("signaling_closed")
            self.ws=None
        return ws

    def start(self, directory, host="0.0.0.0", port=18766):
        if self.thread and self.thread.is_alive():
            return
        self.stopping.clear()
        context, self.fingerprint = tls_identity(self.vault,directory)
        if not self.vault.has("connect_token"):
            self.vault.set("connect_token",secrets.token_urlsafe(32))
        self.thread=threading.Thread(target=self.run,args=(context,host,port),daemon=True)
        self.thread.start()

    def run(self, context, host, port):
        from aiohttp import web
        self.loop=asyncio.new_event_loop()
        asyncio.set_event_loop(self.loop)
        async def serve():
            app=web.Application()
            app.router.add_get("/v1/connect",self.socket)
            self.runner=web.AppRunner(app,access_log=None)
            await self.runner.setup()
            await web.TCPSite(self.runner,host,port,ssl_context=context).start()
        try:
            self.loop.run_until_complete(serve())
            if not self.stopping.is_set():
                self.ready.set()
                self.notice("Nexus Connect disponível por WSS na porta " + str(port) + ".")
                self.loop.run_forever()
        except Exception:
            self.notice("Nexus Connect não iniciou. Confira a porta e as dependências.")
        finally:
            self.loop.run_until_complete(self.cleanup())
            self.loop.close()
            self.ready.clear()

    def command(self, kind, ident=""):
        if not self.ready.is_set():
            return
        async def execute():
            try:
                if ident and (not self.call or self.call["id"] != ident):
                    return
                if kind=="start":
                    await self.ring("desktop")
                elif kind=="accept":
                    await self.accept(ident)
                else:
                    await self.finish(kind)
            except ValueError:
                self.notice("A chamada Connect não está disponível nesse estado.")
        asyncio.run_coroutine_threadsafe(execute(),self.loop)

    async def cleanup(self):
        if self.call and self.call.get("timer"):
            self.call["timer"].cancel()
        await self.finish("shutdown")
        if self.ws:
            await self.ws.close()
        if self.runner:
            await self.runner.cleanup()

    def stop(self):
        self.stopping.set()
        if self.ready.is_set():
            async def shutdown():
                await self.cleanup()
                self.loop.stop()
            asyncio.run_coroutine_threadsafe(shutdown(),self.loop)
