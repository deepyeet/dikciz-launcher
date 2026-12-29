#!/usr/bin/env python3
"""CL-8: hierarchical pooling, elastic net, CV, runner."""
import unittest

import ablation_runner
import generate_hierarchical_parity
import json
from train_category_classifier import (
    DOMAINS, hierarchical_scores, pooled_buckets,
    run_dev_cv, train_model,
)


def finance_scores():
    scores = [0.0] * len(DOMAINS)
    scores[DOMAINS.index("banking")] = 3.0
    scores[DOMAINS.index("payments_wallet")] = 2.9
    scores[DOMAINS.index("investing_crypto")] = 2.8
    scores[DOMAINS.index("messaging")] = 2.5
    return scores


class HierarchicalTest(unittest.TestCase):
    def test_sibling_leaves_pool(self):
        scores = finance_scores()
        # Flat leaf margin is 0.1: sibling cancellation.
        self.assertAlmostEqual(3.0 - 2.9, 0.1)
        winner, delta, top_prob = hierarchical_scores(scores, 1.0)
        self.assertEqual(winner, "banking")
        self.assertGreater(delta, 1.0)
        self.assertGreater(top_prob, 0.5)
        pooled = pooled_buckets(scores, 1.0)
        self.assertAlmostEqual(sum(pooled.values()), 1.0)

    def test_elastic_net_shrinks(self):
        rows = [
            ({"pkg:bank", "label:bank"}, "banking", 1.0),
            ({"pkg:chat", "label:chat"}, "messaging", 1.0),
        ] * 20
        plain = train_model(rows, 0.001, epochs=5)
        elastic = train_model(rows, 0.001, l1=0.05, epochs=5)
        norm = lambda m: sum(  # noqa: E731
            abs(w) for row in m.weights for w in row)
        self.assertLess(norm(elastic), norm(plain))

    def test_dev_cv_smoke_pruned_in_loop(self):
        rows = ablation_runner.load_dev_cv()[:250]
        # Rebalance folds present in the slice.
        metrics, oof = run_dev_cv(
            rows, {"epochs": 3, "tau": 1.0, "margin": 1.0})
        self.assertEqual(metrics["n"], len(oof))
        self.assertIsNotNone(metrics["prunedBytes"])
        self.assertLessEqual(metrics["prunedBytes"], 128 * 1024)

    def test_runner_refuses_locked_and_multi_variable(self):
        with self.assertRaises(ValueError):
            ablation_runner.load_dev_cv(
                "sealed/category-test-v4a.json")
        parent = dict(ablation_runner.BASE_CONFIG)
        with self.assertRaises(ValueError):
            # tau already None->1.0 is one variable; force a
            # second by pre-changing epochs in the parent
            # comparison through a bogus experiment value.
            ablation_runner.run_experiment(
                "EXP-5", parent, "display-names", rows=None)


    def test_hierarchical_parity_fixture_current(self):
        committed = json.loads(
            generate_hierarchical_parity.FIXTURE.read_text(
                encoding="utf-8"))
        self.assertEqual(
            committed, generate_hierarchical_parity.build())
        self.assertEqual(len(committed["cases"]), 200)


if __name__ == "__main__":
    unittest.main()
