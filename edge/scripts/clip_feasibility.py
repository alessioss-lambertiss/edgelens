import statistics
import sys
import time
from pathlib import Path

import open_clip
import psutil
import torch
from PIL import Image

CLASSES = {
    'monument': ['a photo of a monument', 'a photo of a famous landmark', 'a photo of a historic building'],
    'statue': ['a photo of a statue', 'a photo of a sculpture', 'a photo of a marble statue'],
    'food': ['a photo of a dish of food', 'a close-up of a meal', 'a photo of a plate of food'],
    'furniture': ['a photo of a piece of furniture', 'a photo of a chair or a table', 'a photo of a sofa'],
    'other': ['a photo of an everyday object', 'a photo of a landscape', 'a photo of an animal'],
}


def rss_mb():
    return psutil.Process().memory_info().rss / 1e6


def main(folder):
    ram_before = rss_mb()
    model, _, preprocess = open_clip.create_model_and_transforms('ViT-B-32', pretrained='laion2b_s34b_b79k')
    tokenizer = open_clip.get_tokenizer('ViT-B-32')
    model.eval()
    names = list(CLASSES)
    with torch.no_grad():
        feats = []
        for name in names:
            emb = model.encode_text(tokenizer(CLASSES[name]))
            emb = emb / emb.norm(dim=-1, keepdim=True)
            mean = emb.mean(dim=0)
            feats.append(mean / mean.norm())
        text = torch.stack(feats)
        scale = model.logit_scale.exp().item()
    print(f'Modello caricato. RAM: {ram_before:.0f} -> {rss_mb():.0f} MB')

    exts = ('.jpg', '.jpeg', '.png')
    photos = sorted(p for p in Path(folder).expanduser().rglob('*') if p.suffix.lower() in exts)
    print(f'Foto trovate: {len(photos)}')

    times = []
    correct = 0
    labeled = 0
    for i, path in enumerate(photos):
        start = time.perf_counter()
        img = preprocess(Image.open(path).convert('RGB')).unsqueeze(0)
        with torch.no_grad():
            feat = model.encode_image(img)
            feat = feat / feat.norm(dim=-1, keepdim=True)
            probs = (scale * feat @ text.T).softmax(dim=-1)[0]
        ms = (time.perf_counter() - start) * 1000
        best = int(probs.argmax())
        label = path.parent.name
        mark = ''
        if label in CLASSES:
            labeled += 1
            if names[best] == label:
                correct += 1
                mark = 'OK'
            else:
                mark = 'ERRORE'
        if i > 0:
            times.append(ms)
        print(f'{label}/{path.name}: {names[best]} ({probs[best].item():.2f}) {ms:.0f} ms {mark}')

    if times:
        times.sort()
        p95 = times[min(len(times) - 1, int(len(times) * 0.95))]
        print(f'Tempo per immagine (la prima esclusa): mediana {statistics.median(times):.0f} ms, p95 {p95:.0f} ms')
    print(f'Accuratezza: {correct}/{labeled}')
    print(f'RAM finale: {rss_mb():.0f} MB')


if __name__ == '__main__':
    if len(sys.argv) != 2:
        sys.exit('Uso: python scripts/clip_feasibility.py <cartella-foto>')
    main(sys.argv[1])
