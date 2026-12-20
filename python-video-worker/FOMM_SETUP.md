# FOMM scene animation for Riksdo

This worker adds image animation using the First Order Motion Model (FOMM).
It is separate from the Spring Boot Render service because FOMM inference needs
a compatible PyTorch environment and preferably an NVIDIA GPU.

## Model setup

1. Create a Python 3.8 environment on a GPU-capable host.
2. Install a PyTorch build matching that host's CUDA version.
3. Install this worker's HTTP dependencies:
   `pip install -r requirements-fomm.txt`
4. Clone the upstream research repository:
   `git clone https://github.com/rkuo2000/first-order-model /opt/first-order-model`
5. Install the upstream repository's Python dependencies in the same environment:
   `pip install -r /opt/first-order-model/requirements.txt`
6. Obtain a compatible pretrained checkpoint through a legitimate source and
   place it at `/models/vox.pth.tar` (or set `FOMM_CHECKPOINT`).
6. Set `FOMM_CONFIG` to the matching YAML config. The default is
   `/opt/first-order-model/config/vox-256.yaml`.

The checkpoint must match the selected config. This repository does not bundle
model weights. The Vox checkpoint is intended for face-like imagery; it is not
a general human-body or arbitrary-scene motion model.

## Start

```bash
export RIKSDO_WORKER_TOKEN='use-a-long-random-secret'
uvicorn fomm_worker:app --host 0.0.0.0 --port 8765
```

Check `GET /health`. It reports `not_ready` until the repository, config and
checkpoint are present.

## Animate one scene

Send a still image and a short driving video:

```bash
curl -X POST http://HOST:8765/animate \
  -H "Authorization: Bearer $RIKSDO_WORKER_TOKEN" \
  -F "source_image=@scene.png" \
  -F "driving_video=@motion-reference.mp4" \
  --output animated-scene.mp4
```

The output is a scene clip that can be passed to Riksdo's existing video
assembly pipeline. Use only motion-reference footage you have permission to use.

## Hosting note

Do not deploy this worker on the existing free Render CPU web service. That
service does not provide the GPU resources needed for practical FOMM inference.
This code is committed and ready to run on a compatible GPU host, but generation
will not work until a checkpoint and GPU-capable host are configured.
