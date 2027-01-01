// The same module runs in the page and the audio rendering thread. The processor
// sends only the input channel, leaving its output silent to avoid mic feedback.
if (typeof AudioWorkletProcessor !== 'undefined') {
  registerProcessor('purragan-input', class extends AudioWorkletProcessor {
    process(inputs) {
      const samples = inputs[0][0];
      if (samples?.length) this.port.postMessage(samples);
      return true;
    }
  });
}

const RATE = 16000;
const SECONDS = 30;

// Silence can be retried on the same input. A device or permission failure cannot.
export class NoSpeechError extends Error {}

async function pcm(buffer) {
  if (!buffer.length) throw new NoSpeechError('В записи нет звука.');
  if (buffer.duration > SECONDS) throw new Error('Выберите запись длиной до 30 секунд.');
  if (buffer.numberOfChannels !== 1 || buffer.sampleRate !== RATE) {
    const render = new OfflineAudioContext(1, Math.ceil(buffer.duration * RATE), RATE);
    const source = render.createBufferSource();
    source.buffer = buffer;
    source.connect(render.destination);
    source.start();
    buffer = await render.startRendering();
  }
  const samples = buffer.getChannelData(0);
  const bytes = new DataView(new ArrayBuffer(samples.length * 2));
  let audible = false;
  for (let i = 0; i < samples.length; i++) {
    const scale = samples[i] < 0 ? 32768 : 32767;
    const sample = Math.max(-32768, Math.min(32767, Math.round(samples[i] * scale)));
    if (sample) audible = true;
    bytes.setInt16(i * 2, sample, true);
  }
  if (!audible) throw new NoSpeechError('В записи только тишина. Проверьте источник звука.');
  return bytes.buffer;
}

export async function decodeFile(file) {
  if (!file?.size) throw new Error('Аудиофайл пуст.');
  const decoder = new OfflineAudioContext(1, 1, RATE);
  let audio;
  try {
    audio = await decoder.decodeAudioData(await file.arrayBuffer());
  } catch (cause) {
    throw new Error('Браузер не смог прочитать запись. Попробуйте WAV.', {cause});
  }
  return pcm(audio);
}

// Silero consumes 32 ms frames. Accumulate four per local request.
export class Endpoint {
  voiced = 0;
  silent = 0;
  started = false;
  push(score) {
    if(score >= (this.started ? .35 : .55)){
      this.silent = 0;
      if(++this.voiced >= 4)this.started = true;
    }else{
      if(!this.started)this.voiced = 0;
      this.silent++;
    }
  }
  get done(){return this.started && this.silent >= 30}
}

// A dialogue can own one input across turns. Each turn still has its own
// processor, samples, endpoint detector and outstanding VAD requests.
export function microphoneSession() {
  if (!navigator.mediaDevices?.getUserMedia || !window.AudioWorkletNode) {
    throw new Error('Микрофон недоступен. Откройте локальный стенд в Chrome или Safari.');
  }
  const context = new AudioContext();
  let stream, closed = false;
  function close() {
    if (closed) return;
    closed = true;
    window.removeEventListener('pagehide', close);
    stream?.getTracks().forEach(track => track.stop());
    context.close().catch(error => console.warn('Не удалось закрыть аудиоконтекст', error.name));
  }
  window.addEventListener('pagehide', close);
  return {
    context, close,
    async open() {
      if (context.state !== 'running') await context.resume();
      if (!stream && !closed) {
        await context.audioWorklet.addModule(import.meta.url);
        if (closed) throw new Error('Запись отменена.');
        const input = await navigator.mediaDevices.getUserMedia({audio: {channelCount: 1, noiseSuppression:true}});
        if (closed) input.getTracks().forEach(track => track.stop());
        else stream = input;
      }
      const track = stream?.getAudioTracks()[0];
      if (closed || track?.readyState !== 'live') throw new Error('Микрофон отключён.');
      track.enabled = true;
      return stream;
    }
  };
}

export async function startRecording(onLevel, onFinish, onStatus, session) {
  const device = session || microphoneSession();
  const {context} = device;
  const controller = new AbortController();
  let stream, source, recorder, timer, failure;
  let active = true;

  function detach() {
    if (!active) return;
    active = false;
    controller.abort();
    clearTimeout(timer);
    window.removeEventListener('pagehide', cancel);
    if (stream) {
      const track = stream.getAudioTracks()[0];
      track.onended = null;
      track.enabled = false;
    }
    source?.disconnect();
    if (recorder) {
      recorder.port.onmessage = null;
      recorder.port.close();
      recorder.disconnect();
    }
  }
  function cancel() {
    detach();
    device.close();
  }

  try {
    stream = await device.open();
    const rate = context.sampleRate;
    const data = new Float32Array(rate * SECONDS);
    let length = 0;
    let nextLevel = 0;
    let frames = 0, pending = false, auto = true;
    const endpoint = new Endpoint();
    const packet = new Float32Array(320 + 2048);
    const boundary = k => Math.round(k * rate / RATE);
    function fail(message){
      failure = new Error(message);
      cancel();
      onFinish();
    }
    async function detect(){
      pending = true;
      try{
        // Absolute sample coordinates avoid accumulating rounding drift at 44.1 kHz.
        // The ASR keeps the original audio, separate from this detector input.
        while(active && boundary(frames+2048) <= length){
          for(let i=0;i<2048;i++){
            const start=boundary(frames+i),end=boundary(frames+i+1);
            let sum=0;
            for(let j=start;j<end;j++)sum+=data[j];
            packet[320+i]=end>start ? sum/(end-start) : data[start];
          }
          const timeout=setTimeout(()=>controller.abort(), 2000);
          let result;
          try{
            const reply=await fetch('/api/vad',{method:'POST',headers:{'Content-Type':'application/octet-stream'},
              body:packet,signal:controller.signal});
            if(!reply.ok)throw new Error('VAD');
            result=new Float32Array(await reply.arrayBuffer());
          }finally{clearTimeout(timeout)}
          if(!active)return;
          if(result.length!==324)throw new Error('VAD');
          packet.set(result.subarray(0,320));
          frames+=2048;
          const before=endpoint.started;
          for(const score of result.subarray(320))endpoint.push(score);
          if(!before && endpoint.started)onStatus('Слышу вас. После паузы отправлю команду');
        }
        // Never stop on a stale prediction if later frames have already arrived.
        if(!active)return;
        if(endpoint.done)onFinish();
        else if(!endpoint.started && frames>=8*RATE){
          failure = new NoSpeechError('Не услышал речь. Попробуйте ещё раз.');
          if (session) detach();
          else cancel();
          onFinish();
        }
      }catch(err){
        if(active){
          auto=false;
          onStatus('Автоотправка недоступна. Нажмите ещё раз для отправки');
        }
      }finally{pending=false}
    }
    recorder = new AudioWorkletNode(context, 'purragan-input', {
      channelCount: 1, channelCountMode: 'explicit'
    });
    recorder.port.onmessage = event => {
      if (!active || length >= data.length) return;
      const block = event.data.subarray(0, data.length - length);
      data.set(block, length);
      length += block.length;
      if(auto && !pending && length>=boundary(frames+2048))detect();
      if (length >= nextLevel) {
        let energy = 0;
        for (const sample of block) energy += sample * sample;
        onLevel(Math.min(1, 6 * Math.sqrt(energy / block.length)));
        nextLevel = length + rate / 30;
      }
    };
    function interrupted() {
      if (!active) return;
      fail('Связь с микрофоном прервалась. Попробуйте ещё раз.');
    }
    stream.getAudioTracks()[0].onended = interrupted;
    recorder.onprocessorerror = interrupted;
    source = context.createMediaStreamSource(stream);
    source.connect(recorder).connect(context.destination);
    window.addEventListener('pagehide', cancel);
    timer = setTimeout(()=>fail('Запись достигла 30 секунд. Команда не отправлена.'), SECONDS * 1000);
    return {
      cancel,
      // A typed answer may supersede this recording while the dialogue continues.
      discard: session ? detach : cancel,
      async stop() {
        if (failure) throw failure;
        if (!active) throw new Error('Запись завершена.');
        if (session) detach();
        else cancel();
        if (!length) throw new NoSpeechError('Не удалось записать звук. Повторите команду.');
        const audio = new AudioBuffer({numberOfChannels: 1, length, sampleRate: rate});
        audio.copyToChannel(data.subarray(0, length), 0);
        return pcm(audio);
      }
    };
  } catch (cause) {
    cancel();
    const denied = cause.name === 'NotAllowedError' || cause.name === 'SecurityError';
    throw new Error(denied ? 'Разрешите доступ к микрофону в настройках браузера.'
      : 'Не удалось включить микрофон. Проверьте подключение и доступ.', {cause});
  }
}
