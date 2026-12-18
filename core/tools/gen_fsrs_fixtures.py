"""Generates core/src/test/resources/fsrs/py_fsrs_reference.json from py-fsrs (fuzz off).

Run: python -I gen_fsrs_fixtures.py <output.json>   (with `pip install fsrs==6.3.4` in a venv)
"""
import json
import random
import sys
from datetime import datetime, timedelta, timezone
from importlib.metadata import version

from fsrs import Card, Rating, Scheduler, State

START = datetime(2026, 1, 5, 9, 0, 0, tzinfo=timezone.utc)
STATE_NAMES = {State.Learning: "LEARNING", State.Review: "REVIEW", State.Relearning: "RELEARNING"}


def millis(dt):
    return int(round(dt.timestamp() * 1000))


def snapshot(card):
    return {
        "state": STATE_NAMES[card.state],
        "step": card.step,
        "stability": card.stability,
        "difficulty": card.difficulty,
        "due": millis(card.due),
        "lastReview": millis(card.last_review) if card.last_review else None,
    }


def next_time(rng, card, now):
    """A review time after `now`: on time, late, early, or within minutes/hours."""
    roll = rng.random()
    if roll < 0.30:
        t = card.due
    elif roll < 0.50:
        t = card.due + timedelta(days=rng.randint(1, 60), minutes=rng.randint(0, 1439))
    elif roll < 0.65:
        span = max(card.due - now, timedelta(minutes=1))
        t = now + span * rng.uniform(0.05, 0.95)
    elif roll < 0.82:
        t = now + timedelta(minutes=rng.randint(1, 30))
    else:
        t = now + timedelta(hours=rng.randint(1, 80), minutes=rng.randint(0, 59))
    t = t.replace(microsecond=(t.microsecond // 1000) * 1000)
    if t <= now:
        t = now + timedelta(seconds=1)
    return t


def run_case(name, scheduler, ratings_and_times):
    card = Card(card_id=1, due=START)
    steps = []
    for rating, at in ratings_and_times(card):
        r_before = scheduler.get_card_retrievability(card, at) if card.last_review else None
        card, _ = scheduler.review_card(card, rating, at)
        steps.append({
            "rating": int(rating),
            "reviewAt": millis(at),
            "retrievabilityBefore": r_before,
            "expected": snapshot(card),
        })
    return {"name": name, "desiredRetention": scheduler.desired_retention, "steps": steps}


def random_case(seed, retention, length):
    rng = random.Random(seed)
    scheduler = Scheduler(desired_retention=retention, enable_fuzzing=False)

    def gen(_card):
        card = Card(card_id=1, due=START)
        now = START
        for _ in range(length):
            weights = [0.2, 0.15, 0.5, 0.15]
            rating = Rating(rng.choices([1, 2, 3, 4], weights)[0])
            at = now if not card.last_review else next_time(rng, card, now)
            yield rating, at
            card, _ = scheduler.review_card(card, rating, at)
            now = at

    return run_case(f"random-seed{seed}-r{retention}", scheduler, gen)


def scripted_case(name, script, retention=0.9):
    """script: list of (rating, minutes after previous review, or 'due')."""
    scheduler = Scheduler(desired_retention=retention, enable_fuzzing=False)

    def gen(_card):
        card = Card(card_id=1, due=START)
        now = START
        for rating, delay in script:
            at = card.due if delay == "due" else now + timedelta(minutes=delay)
            yield Rating(rating), at
            card, _ = scheduler.review_card(card, Rating(rating), at)
            now = at

    return run_case(name, scheduler, gen)


def main(out):
    cases = []
    for first in (1, 2, 3, 4):
        cases.append(scripted_case(f"first-rating-{first}", [(first, 0)]))
    cases.append(scripted_case("learning-good-good", [(3, 0), (3, "due"), (3, "due")]))
    cases.append(scripted_case("learning-hard-at-step0-and-step1", [(2, 0), (2, "due"), (3, "due"), (2, "due"), (3, "due")]))
    cases.append(scripted_case("learning-again-resets", [(3, 0), (1, "due"), (3, "due"), (3, "due")]))
    cases.append(scripted_case("lapse-and-relearning", [(3, 0), (3, "due"), (3, "due"), (1, "due"), (2, "due"), (3, "due"), (1, "due"), (1, "due"), (4, "due")]))
    cases.append(scripted_case("review-same-day-short-term", [(4, 0), (3, 60), (2, 120), (1, 30), (3, "due")]))
    cases.append(scripted_case("long-easy-chain", [(4, 0)] + [(4, "due")] * 15))
    cases.append(scripted_case("long-good-chain", [(3, 0)] + [(3, "due")] * 20))
    cases.append(scripted_case("hard-chain", [(2, 0)] + [(2, "due")] * 15))
    cases.append(scripted_case("very-overdue", [(3, 0), (3, "due"), (3, 60 * 24 * 400), (1, 60 * 24 * 900), (3, "due")]))
    cases.append(scripted_case("max-interval", [(4, 0)] + [(4, "due")] * 30))
    for retention in (0.80, 0.95):
        cases.append(scripted_case(f"good-chain-r{retention}", [(3, 0)] + [(3, "due")] * 8, retention))
    seed = 0
    for retention, count in ((0.9, 160), (0.8, 20), (0.95, 20), (0.7, 10), (0.99, 10)):
        for _ in range(count):
            seed += 1
            cases.append(random_case(seed, retention, random.Random(seed * 7919).randint(5, 30)))
    doc = {
        "generator": f"py-fsrs {version('fsrs')}",
        "parameters": list(Scheduler().parameters),
        "learningStepsSeconds": [60, 600],
        "relearningStepsSeconds": [600],
        "maximumInterval": 36500,
        "startMillis": millis(START),
        "cases": cases,
    }
    with open(out, "w") as f:
        json.dump(doc, f, separators=(",", ":"))
    print(f"{len(cases)} cases, {sum(len(c['steps']) for c in cases)} reviews")


if __name__ == "__main__":
    main(sys.argv[1])
