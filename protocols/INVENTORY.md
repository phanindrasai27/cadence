# Rule inventory

How to read this. A rule is a place validate.py reports: one `err()` or
`warn()` call site. Its id is a slug of the literal text it prints with the
interpolated parts removed, so the same rule in two files gets the same id and a
rule only one file has stands out.

`proven by` is the case that fired it, under the strict rule: a rule counts only
when a case that names it fires it. That is why the counts are one number rather
than two: 138 `err` rules, 66 proven, 72 unproven;
4 `warn` rules, none proven; 142 report sites in all.

The unproven tail is a named gap, not a claim that those rules do not work:
main had 104 rules against 73 cases before the merge, so the property predates
this change. It is the follow-up, not a reason to hold.

## Rules in main's file with no counterpart here

| rule in main | what happened | counterpart | why |
| --- | --- | --- | --- |
| `paper-has-no-id-so-no-disclosure-can-name-it` | renamed | `paper-has-no-key-so-no-disclosure-can-name-it` | papers carry `key` in the schema and the data; main read `id` |
| `paper-id-must-be-lower-case-letters-digits-and-hyphens` | renamed | `paper-key-must-be-lower-case-letters-digits-and-hyphens` | same pattern, same rule, the field's own name |
| `duplicate-paper-id` | renamed | `duplicate-paper-key` | same check on the same list |
| `disclosure-has-no-paper-id` | renamed | `disclosure-has-no-key` | a disclosure names the paper's `key` |
| `disclosure-is-a-bare-string-it-must-be-an-object-with-a-paper-id-or-no` | renamed | `disclosure-is-a-bare-string-it-must-be-an-object-with-a-key-or-nothing` | same rule, same message shape |
| `if-missed-action-is-not-in-the-closed-set` | replaced | `if-missed-action-names-a-scheduling-verb-if-missed-may-offer-a-substit` | the schema carries no enum for if_missed.action, and main's enum rejected two actions the library's data uses; the narrower rule cannot rot |
| `if-missed-action-schedules-a-protocol-if-missed-may-only-offer-a-subst` | kept, reworded | `if-missed-action-names-a-scheduling-verb-if-missed-may-offer-a-substit` | same rule, said in terms of what it refuses rather than the closed set it came from |
| `unknown-key-this-object-is-closed-to` | replaced | `schema_check.py: unknown key <k>; allowed keys are [...]` | walk_closed is deleted; schema_check refuses an undeclared key at 281 of 281 closed levels main's walker reached, plus the level behind a $ref (levels.py) |
| `validator-config-allowed-if-missed-keys-include-scheduling-fields` | dropped by ruling | `DEAD-RULES.md section 7` | a startup assertion about two constants; the constants are still applied to the data, so the data outcome is unchanged |
| `validator-config-if-missed-actions-also-listed-as-scheduling` | dropped by ruling | `DEAD-RULES.md section 7` | same shape as the one above |

## Every rule in the merged file

| rule | file | line | in main | proven by |
| --- | --- | --- | --- | --- |
| `anytime-appears-twice` | validate.py | 830 | yes | mutation: M27 same protocol twice in a phase |
| `carries-a-duration-but-no-dose-basis-for-duration-min` | validate.py | 654 | no | mutation: L12 duration without basis |
| `claim-tiers-entry-is-expected-an-object` | validate.py | 383 | yes | fuzz: claim_tiers entry as a string |
| `claim-tiers-must-be-a-list` | validate.py | 378 | yes | fuzz: claim_tiers as a string |
| `conflict-is-not-a-protocol-id` | validate.py | 792 | yes | fuzz: conflict names an unknown protocol |
| `contraindication-condition-is-not-in-condition-vocabulary` | validate.py | 779 | no | mutation: L21 unknown condition |
| `counts-is-expected` | validate.py | 951 | yes | fuzz: wrong type at protocols[0].category |
| `day-duplicate-phase-id-in` | validate.py | 810 | yes | mutation: M29 duplicate phase id |
| `disclosure-entry-is-expected-an-object` | validate.py | 195 | yes | fuzz: disclosure entry is a number |
| `disclosure-for-covers-but-never-names-it-expected-one-of-in-the-text` | validate.py | 233 | yes | mutation: M35 disclosure never names its topic |
| `disclosure-for-covers-which-that-paper-does-not-declare-in-requires-di` | validate.py | 215 | yes | mutation: M10 disclosure covers an undeclared topic |
| `disclosure-has-unknown-key-allowed-keys-are` | validate.py | 198 | yes | fuzz: unknown key at protocols[0].evidence.disclosures[0] |
| `disclosure-names-paper-which-this-entry-does-not-cite` | validate.py | 203 | yes | mutation: M02 disclosure for uncited paper |
| `dose-basis-carries-verified-but-is-not-tested` | validate.py | 709 | no | mutation: L16 verified on a heuristic |
| `dose-basis-claims-but-its-source-key-resolves-to-no-source-or-paper` | validate.py | 700 | no | mutation: L13 tested pointing nowhere |
| `dose-basis-is-but-carries-no-verified-value` | validate.py | 705 | no | mutation: L14 tested without verified |
| `dose-basis-needs-a-verified-note-saying-who-opened-what` | validate.py | 707 | no | mutation: L15 tested without verified note |
| `dose-summary-by-basis-is-stale-run-build-py` | validate.py | 885 | no | mutation: L22 stale dose summary |
| `dose-summary-groups-misses-or-misplaces` | validate.py | 928 | no | mutation: L22 stale dose summary |
| `dose-summary-sentence-does-not-state-run-build-py` | validate.py | 915 | no | mutation: L22 stale dose summary |
| `duplicate-protocol-ids` | validate.py | 606 | yes | mutation: L01 duplicate id |
| `established-paper-needs-a-url-or-a-doi-a-citation-alone-cannot-be-chec` | validate.py | 166 | yes | mutation: M06 citation: 'some blog post' |
| `established-tier-requires-at-least-one-paper-well-documented-in-our-ow` | validate.py | 724 | yes | mutation: L10 established without paper |
| `evidence-papers-must-be-a-list` | validate.py | 721 | yes | fuzz: papers as an object |
| `evidence-summary-is-empty` | validate.py | 715 | yes | fuzz: empty evidence summary |
| `grades-window-min-but-window-is-dose-is-not-set` | validate.py | 666 | no | mutation: L17 dose window unflagged |
| `id-lock-was-removed-or-renamed-that-is-a-migration-not-an-edit` | validate.py | 861 | yes | fuzz: a protocol removed, id lock unchanged |
| `if-missed-action-is-none-but-it-carries-a-message-none-means-there-is-` | validate.py | 440 | yes | mutation: M23 action none with a message |
| `if-missed-action-names-a-scheduling-verb-if-missed-may-offer-a-substit` | validate.py | 431 | no | mutation: M07 reference-only via prompt_today |
| `if-missed-action-needs-a-message-every-action-except-none-shows-a-line` | validate.py | 445 | yes | fuzz: if_missed message empty on a substitute action |
| `if-missed-carries-unknown-key-allowed-keys-are` | validate.py | 422 | yes | fuzz: unknown key at protocols[0].if_missed |
| `is-cited-but-not-in-papers-lock-json-add-it-deliberately-with-the-topi` | validate.py | 328 | yes | mutation: M17 paper key renamed |
| `lists-itself-as-a-conflict` | validate.py | 790 | yes | mutation: M30 protocol conflicts with itself |
| `minimal-day-repeats-a-protocol` | validate.py | 840 | yes | mutation: M28 duplicate minimal-day entry |
| `minimal-day-unknown-protocol` | validate.py | 843 | yes | fuzz: minimal day names an unknown protocol |
| `no-papers-lock-json-without-it-the-disclosure-requirement-lives-only-i` | validate.py | 250 | yes | fuzz: papers lock absent |
| `no-protocols-id-lock-json-the-id-lock-fails-closed-run-python3-validat` | validate.py | 865 | yes | mutation: M31 id lock absent |
| `no-protocols-schema-json-the-validator-cannot-check-that-the-schema-ag` | validate.py | 522 | yes | fuzz: schema absent |
| `paper-has-a-url-that-is-not-http-s` | validate.py | 162 | yes | fuzz: paper url is not a URL |
| `paper-requires-disclosure-must-be-a-list-of-topics` | validate.py | 172 | yes | fuzz: requires_disclosure as a string |
| `papers-lock-json-every-entry-must-be-an-object` | validate.py | 263 | yes | fuzz: lock entry is not an object |
| `papers-lock-json-has-requires-null-null-is-not-an-empty-list-write-for` | validate.py | 290 | no | mutation: M42 lock requires is null |
| `papers-lock-json-needs-a-requires-list-even-an-empty-one` | validate.py | 302 | yes | fuzz: lock requires not a list |
| `papers-lock-json-needs-the-citation-it-pins` | validate.py | 314 | yes | fuzz: lock entry without a citation |
| `papers-lock-json-papers-must-be-a-non-empty-list` | validate.py | 258 | yes | fuzz: papers lock without a papers list |
| `papers-lock-json-topic-has-no-wording-rule-in-validate-py-add-one-so-a` | validate.py | 308 | yes | fuzz: lock invents a topic |
| `per-week-total-is-dose-is-set-but-per-week-minutes-is-ungraded` | validate.py | 672 | no | mutation: L19 week total ungraded |
| `phase-appears-twice-in-one-phase-the-screen-would-show-it-twice` | validate.py | 818 | yes | mutation: M27 same protocol twice in a phase |
| `phase-unknown-protocol` | validate.py | 821 | yes | mutation: L05 slot points at nothing |
| `reference-only-must-carry-the-not-advice-tag` | validate.py | 802 | yes | fuzz: reference_only without the not_advice tag |
| `reference-only-must-have-a-null-anchor-so-no-scheduler-can-place-it` | validate.py | 630 | yes | mutation: L08 reference-only with anchor |
| `reference-only-must-have-a-null-window-min-so-no-scheduler-can-prompt-` | validate.py | 632 | yes | mutation: L07 reference-only with window |
| `reference-only-must-keep-if-missed-message-empty-there-is-nothing-to-h` | validate.py | 453 | yes | fuzz: reference_only given a message |
| `reference-only-must-not-carry-a-done-label-there-is-nothing-to-complet` | validate.py | 636 | yes | mutation: L09 reference-only with done label |
| `reference-only-must-set-practice-scheduled-to-false` | validate.py | 634 | yes | fuzz: reference_only marked scheduled |
| `reference-only-protocol-is-placed-in-the-day` | validate.py | 837 | yes | mutation: L06 reference-only scheduled |
| `schema-check-py-is-missing-so-the-data-is-not-checked-against-its-sche` | validate.py | 530 | no | fuzz: schema_check.py absent |
| `schema-enum-not-found-at` | validate.py | 563 | yes | fuzz: schema loses an enum |
| `schema-id-does-not-match-schema-version` | validate.py | 527 | yes | fuzz: bogus pattern at schema_version |
| `schema-must-be-a-closed-object-additionalproperties-false-or-a-key-not` | validate.py | 584 | yes | fuzz: schema reopens a closed object |
| `schema-properties-not-found-at` | validate.py | 576 | yes | fuzz: schema loses a properties block |
| `source-has-a-malformed-timestamp-expected-hh-mm-ss-with-hours-under-24` | validate.py | 758 | yes | fuzz: wrong type at protocols[0].sources[0].timestamps[0] |
| `source-timestamps-must-be-a-list` | validate.py | 754 | yes | fuzz: timestamps as a string |
| `source-without-date` | validate.py | 749 | yes | mutation: L04 episode without date |
| `sub-claim-repeats-the-entry-s-headline-claim-a-split-that-does-not-spl` | validate.py | 389 | yes | mutation: M47 sub-claim repeats the entry's headline |
| `window-is-the-app-s-construction-but-has-no-window-note` | validate.py | 664 | no | mutation: L18 constructed window no note |
| `anchor-not-declared-in-anchors` | validate.py | 639 | yes | unproven |
| `anytime-unknown-protocol` | validate.py | 833 | yes | unproven |
| `claim-tier-is-not-in-evidence-scale` | validate.py | 395 | yes | unproven |
| `claim-tiers-entry-has-no-claim-text` | validate.py | 387 | yes | unproven |
| `conflicts-with-but-does-not-list-a-one-way-edge-fires-from-one-side-on` | validate.py | 794 | yes | unproven |
| `contraindication-action-must-be-ask-a-clinician-or-skip` | validate.py | 784 | no | unproven |
| `contraindication-entry-is-expected-an-object` | validate.py | 776 | no | unproven |
| `contraindication-for-needs-a-note` | validate.py | 786 | no | unproven |
| `disclosure-for-is-characters-a-disclosure-is-a-sentence-not-a-checkbox` | validate.py | 223 | yes | unproven |
| `disclosure-for-must-list-the-topics-it-covers` | validate.py | 206 | yes | unproven |
| `disclosure-has-no-key` | validate.py | 201 | no | unproven |
| `disclosure-is-a-bare-string-it-must-be-an-object-with-a-key-or-nothing` | validate.py | 189 | no | unproven |
| `disclosure-topic-must-be-a-lower-case-token` | validate.py | 211 | yes | unproven |
| `disclosures-must-be-a-list` | validate.py | 184 | yes | unproven |
| `dose-basis-basis-not-allowed` | validate.py | 685 | no | unproven |
| `dose-basis-has-a-guard-without-a-reason` | validate.py | 696 | no | unproven |
| `dose-basis-is-expected-an-object` | validate.py | 682 | no | unproven |
| `dose-basis-names-an-unknown-field` | validate.py | 680 | no | unproven |
| `dose-basis-needs-a-note` | validate.py | 687 | no | unproven |
| `dose-basis-verified-is-but-its-guard-pins` | validate.py | 691 | no | unproven |
| `dose-summary-graded-is-expected-run-build-py` | validate.py | 883 | no | unproven |
| `dose-summary-groups-totals-but-numbers-are-graded-a-row-graded-without` | validate.py | 935 | no | unproven |
| `dose-summary-sentence-is-missing` | validate.py | 887 | no | unproven |
| `duplicate-paper-key` | validate.py | 732 | no | unproven |
| `duplicate-source-key-within-the-protocol` | validate.py | 766 | no | unproven |
| `entry-tier-is-but-its-strongest-sub-claim-is-a-claim-that-is-split-int` | validate.py | 406 | yes | unproven |
| `episode-source-with-no-timestamps` | validate.py | 751 | yes | unproven |
| `every-source-needs-a-key` | validate.py | 764 | no | unproven |
| `evidence-tier-not-in-evidence-scale` | validate.py | 713 | yes | unproven |
| `grades-duration-min-but-carries-no-duration` | validate.py | 656 | no | unproven |
| `id-lock-is-new-add-it-to-protocols-id-lock-json-deliberately` | validate.py | 863 | yes | unproven |
| `if-missed-action-is-it-must-name-what-to-offer-instead-or-none` | validate.py | 428 | no | unproven |
| `if-missed-may-not-carry-nothing-in-if-missed-may-place-a-protocol-in-t` | validate.py | 420 | yes | unproven |
| `if-missed-message-must-be-a-string` | validate.py | 437 | yes | unproven |
| `if-missed-must-be-an-object` | validate.py | 416 | yes | unproven |
| `if-the-requirement-really-changed-edit-papers-lock-json-in-the-same-co` | validate.py | 361 | yes | unproven |
| `minimal-day-reference-only-protocol-must-not-be-scheduled` | validate.py | 845 | yes | unproven |
| `missing-field` | validate.py | 621 | yes | unproven |
| `no-sources` | validate.py | 742 | yes | unproven |
| `optionality-not-in` | validate.py | 623 | yes | unproven |
| `paper-disclosure-topic-must-be-a-lower-case-token` | validate.py | 176 | yes | unproven |
| `paper-entry-is-expected-an-object` | validate.py | 151 | yes | unproven |
| `paper-has-a-malformed-doi` | validate.py | 164 | yes | unproven |
| `paper-has-an-empty-citation` | validate.py | 159 | yes | unproven |
| `paper-has-but-papers-lock-json-pins-the-lock-says-which-paper-the-id-m` | validate.py | 345 | yes | unproven |
| `paper-has-no-key-so-no-disclosure-can-name-it` | validate.py | 155 | no | unproven |
| `paper-key-must-be-lower-case-letters-digits-and-hyphens` | validate.py | 157 | no | unproven |
| `paper-requires-a-disclosure-covering-and-no-disclosure-naming-it-cover` | validate.py | 241 | yes | unproven |
| `papers-lock-json-bad-or-missing-id` | validate.py | 282 | yes | unproven |
| `papers-lock-json-duplicate-id` | validate.py | 285 | yes | unproven |
| `papers-lock-json-entry-carries-unknown-key-allowed-keys-are` | validate.py | 276 | no | unproven |
| `papers-lock-json-has-no-requires-field-every-paper-writes-one-and-when` | validate.py | 296 | no | unproven |
| `papers-lock-json-lists-which-no-entry-cites-dropping-a-paper-is-a-deli` | validate.py | 323 | yes | unproven |
| `papers-lock-json-row-uses-key-lock-rows-carry-id-rename-it-in-the-same` | validate.py | 270 | no | unproven |
| `papers-lock-json-topic-must-be-a-lower-case-token` | validate.py | 306 | yes | unproven |
| `per-week-cannot-ask-for-more-than-seven-sessions` | validate.py | 674 | no | unproven |
| `per-week-minutes-total-must-be-min-max` | validate.py | 677 | no | unproven |
| `per-week-sessions-must-satisfy-1-min-max` | validate.py | 670 | no | unproven |
| `phase-anchor-not-declared` | validate.py | 813 | yes | unproven |
| `phase-reference-only-protocol-must-not-be-scheduled` | validate.py | 826 | yes | unproven |
| `phase-role-not-in` | validate.py | 824 | yes | unproven |
| `practice-dose-basis-must-be-an-object-keyed-by-field` | validate.py | 649 | no | unproven |
| `practice-missing` | validate.py | 627 | yes | unproven |
| `reference-only-but-tier-is` | validate.py | 800 | yes | unproven |
| `reference-only-must-set-if-missed-action-to-none-found-a-reference-ent` | validate.py | 448 | yes | unproven |
| `scheduled-protocol-is-not-placed-anywhere-in-the-day` | validate.py | 852 | yes | unproven |
| `schema` | validate.py | 541 | no | unproven |
| `schema-document` | validate.py | 537 | no | unproven |
| `schema-enum-and-the-library-disagree-on` | validate.py | 567 | yes | unproven |
| `schema-properties-and-validate-py-disagree` | validate.py | 579 | yes | unproven |
| `source-kind-not-in` | validate.py | 745 | yes | unproven |
| `source-without-url` | validate.py | 747 | yes | unproven |
| `sub-claim-is-tiered-stronger-than-its-parent-a-part-cannot-outrank-the` | validate.py | 399 | yes | unproven |
| `variant-source-key-is-not-one-of-this-protocol-s-sources` | validate.py | 769 | no | unproven |
| `window-is-dose-is-set-but-window-min-is-ungraded` | validate.py | 661 | no | unproven |
| `window-min-must-be-start-end-with-start-end` | validate.py | 642 | yes | unproven |
