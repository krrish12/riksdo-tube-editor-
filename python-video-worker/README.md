# Riksdo Python image-to-video assembly worker

This worker implements the image-sequence stage of Riksdo's storyboard workflow:

1. Read the JSON returned by the existing Gemini storyboard endpoint.
2. Generate one still image for each scene using Hugging Face Diffusers and the
   open `stabilityai/sd-turbo` model weights.
3. Use FFmpeg to turn each still into a scene clip and concatenate the clips
   into an MP4 in storyboard order.

## Important free-tier and hardware notes

- The model weights are open to download; inference still requires compute.
- An NVIDIA GPU with CUDA is strongly recommended. CPU mode is supported for
  experimentation but may be extremely slow.
- This worker does not make calls to a paid hosted inference API and does not
  configure billing.
- A standard free Cloud Run CPU instance is not a practical place to run this
  Diffusers image model. Do not deploy this worker there expecting fast image
  generation. Run it on a machine with a compatible GPU, or choose a separately
  verified free image-inference service before connecting it to production.
- The current worker generates silent video. Narration/audio can be added as a
  later assembly stage.

## Install

Python 3.10 or 3.11 is recommended.

```bash
python -m venv .venv
source .venv/bin/activate
pip install -r requirements.txt
```

Install FFmpeg separately and make sure `ffmpeg` is on PATH. For CUDA, install
the PyTorch build matching the machine's CUDA version using the official
PyTorch installation selector before installing the remaining requirements.

## Run

Save the response body from `POST /api/v1/ai/storyboard` as `storyboard.json`.
Then run:

```bash
python generate_video.py --storyboard storyboard.json --aspect-ratio 9:16
```

For landscape output:

```bash
python generate_video.py --storyboard storyboard.json --aspect-ratio 16:9 \
  --output output/riksdo-landscape.mp4
```

The generated PNGs are stored beside the MP4 in a `*-images` folder. Temporary
scene clips are stored in a `*-clips` folder. The final MP4 is written to the
requested output path.

## Run as a local HTTP worker

The optional FastAPI wrapper lets another device on the same trusted network
submit a storyboard and receive the rendered MP4. It still runs inference on
the computer where this worker is started; it does not move inference to
Render or Google Cloud.

Start it on the GPU-capable computer:

```bash
uvicorn worker_api:app --host 0.0.0.0 --port 8765
```

Check `http://127.0.0.1:8765/health` from that computer. The generation
endpoint is `POST /generate` and accepts JSON with a `storyboard` object
(the same object returned by the storyboard endpoint), plus optional
`aspectRatio`, `fps`, `model`, and `device` fields. It returns an MP4
file. Example request:

```json
{
  "storyboard": {
    "title": "Sample",
    "scenes": [
      {"durationSeconds": 5, "visualPrompt": "A sunrise over a calm lake"},
      {"durationSeconds": 5, "visualPrompt": "A quiet forest path in morning light"}
    ]
  },
  "aspectRatio": "9:16",
  "device": "auto"
}
```

For a shared network, set a long random token before starting the server:

```bash
export RIKSDO_WORKER_TOKEN="replace-with-a-long-random-secret"
uvicorn worker_api:app --host 0.0.0.0 --port 8765
```

When configured, requests must include `Authorization: Bearer <token>`.
Do not expose this local worker directly to the public internet. The Android
app is not yet wired to this endpoint; it needs a worker URL and token setting
before it can submit jobs from the phone.
