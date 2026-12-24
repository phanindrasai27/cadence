# Rule inventory

How to read this. A rule is a place validate.py reports: one `err()` or
`warn()` call site. Its id is a slug of the literal text it prints with the
interpolated parts removed, so the same rule in two files gets the same id and a
rule only one file has stands out.

`proven by` is the case that fired it, under the strict rule: a rule counts only
when a case that names it fires it. That is why the counts are one number rather
than two: 137 `err` rules, 65 proven, 72 unproven;
4 `warn` rules, none proven; 141 report sites in all.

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
| `anytime-appears-twice` | validate.py | 880 | yes | mutation: M27 same protocol twice in a phase |
| `carries-a-duration-but-no-dose-basis-for-duration-min` | validate.py | 715 | no | mutation: L12 duration without basis |
| `claim-tiers-entry-is-expected-an-object` | validate.py | 390 | yes | fuzz: claim_tiers entry as a string |
| `claim-tiers-must-be-a-list` | validate.py | 385 | yes | fuzz: claim_tiers as a string |
| `conflict-is-not-a-protocol-id` | validate.py | 842 | yes | fuzz: conflict names an unknown protocol |
| `counts-is-expected` | validate.py | 1001 | yes | fuzz: wrong type at protocols[0].category |
| `day-duplicate-phase-id-in` | validate.py | 860 | yes | mutation: M29 duplicate phase id |
| `disclosure-entry-is-expected-an-object` | validate.py | 202 | yes | fuzz: disclosure entry is a number |
| `disclosure-for-covers-but-never-names-it-expected-one-of-in-the-text` | validate.py | 240 | yes | mutation: M35 disclosure never names its topic |
| `disclosure-for-covers-which-that-paper-does-not-declare-in-requires-di` | validate.py | 222 | yes | mutation: M10 disclosure covers an undeclared topic |
| `disclosure-has-unknown-key-allowed-keys-are` | validate.py | 205 | yes | fuzz: unknown key at protocols[0].evidence.disclosures[0] |
| `disclosure-names-paper-which-this-entry-does-not-cite` | validate.py | 210 | yes | mutation: M02 disclosure for uncited paper |
| `dose-basis-carries-verified-but-is-not-tested` | validate.py | 759 | no | mutation: L16 verified on a heuristic |
| `dose-basis-claims-but-its-source-key-resolves-to-no-source-or-paper` | validate.py | 750 | no | mutation: L13 tested pointing nowhere |
| `dose-basis-is-but-carries-no-verified-value` | validate.py | 755 | no | mutation: L14 tested without verified |
| `dose-basis-needs-a-verified-note-saying-who-opened-what` | validate.py | 757 | no | mutation: L15 tested without verified note |
| `dose-summary-by-basis-is-stale-run-build-py` | validate.py | 935 | no | mutation: L22 stale dose summary |
| `dose-summary-groups-misses-or-misplaces` | validate.py | 978 | no | mutation: L22 stale dose summary |
| `dose-summary-sentence-does-not-state-run-build-py` | validate.py | 965 | no | mutation: L22 stale dose summary |
| `duplicate-protocol-ids` | validate.py | 655 | yes | mutation: L01 duplicate id |
| `established-paper-needs-a-url-or-a-doi-a-citation-alone-cannot-be-chec` | validate.py | 173 | yes | mutation: M06 citation: 'some blog post' |
| `established-tier-requires-at-least-one-paper-well-documented-in-our-ow` | validate.py | 774 | yes | mutation: L10 established without paper |
| `evidence-papers-must-be-a-list` | validate.py | 771 | yes | fuzz: papers as an object |
| `evidence-summary-is-empty` | validate.py | 765 | yes | fuzz: empty evidence summary |
| `grades-window-min-but-window-is-dose-is-not-set` | validate.py | 727 | no | mutation: L17 dose window unflagged |
| `id-lock-was-removed-or-renamed-that-is-a-migration-not-an-edit` | validate.py | 911 | yes | fuzz: a protocol removed, id lock unchanged |
| `if-missed-action-is-none-but-it-carries-a-message-none-means-there-is-` | validate.py | 447 | yes | mutation: M23 action none with a message |
| `if-missed-action-names-a-scheduling-verb-if-missed-may-offer-a-substit` | validate.py | 438 | no | mutation: M07 reference-only via prompt_today |
| `if-missed-action-needs-a-message-every-action-except-none-shows-a-line` | validate.py | 452 | yes | fuzz: if_missed message empty on a substitute action |
| `if-missed-carries-unknown-key-allowed-keys-are` | validate.py | 429 | yes | fuzz: unknown key at protocols[0].if_missed |
| `is-cited-but-not-in-papers-lock-json-add-it-deliberately-with-the-topi` | validate.py | 335 | yes | mutation: M17 paper key renamed |
| `lists-itself-as-a-conflict` | validate.py | 840 | yes | mutation: M30 protocol conflicts with itself |
| `minimal-day-repeats-a-protocol` | validate.py | 890 | yes | mutation: M28 duplicate minimal-day entry |
| `minimal-day-unknown-protocol` | validate.py | 893 | yes | fuzz: minimal day names an unknown protocol |
| `no-papers-lock-json-without-it-the-disclosure-requirement-lives-only-i` | validate.py | 257 | yes | fuzz: papers lock absent |
| `no-protocols-id-lock-json-the-id-lock-fails-closed-run-python3-validat` | validate.py | 915 | yes | mutation: M31 id lock absent |
| `no-protocols-schema-json-the-validator-cannot-check-that-the-schema-ag` | validate.py | 529 | yes | fuzz: schema absent |
| `not-in` | validate.py | 680 | no | mutation: M17 paper key renamed |
| `paper-has-a-url-that-is-not-http-s` | validate.py | 169 | yes | fuzz: paper url is not a URL |
| `paper-requires-disclosure-must-be-a-list-of-topics` | validate.py | 179 | yes | fuzz: requires_disclosure as a string |
| `papers-lock-json-every-entry-must-be-an-object` | validate.py | 270 | yes | fuzz: lock entry is not an object |
| `papers-lock-json-has-requires-null-null-is-not-an-empty-list-write-for` | validate.py | 297 | no | mutation: M42 lock requires is null |
| `papers-lock-json-needs-a-requires-list-even-an-empty-one` | validate.py | 309 | yes | fuzz: lock requires not a list |
| `papers-lock-json-needs-the-citation-it-pins` | validate.py | 321 | yes | fuzz: lock entry without a citation |
| `papers-lock-json-papers-must-be-a-non-empty-list` | validate.py | 265 | yes | fuzz: papers lock without a papers list |
| `papers-lock-json-topic-has-no-wording-rule-in-validate-py-add-one-so-a` | validate.py | 315 | yes | fuzz: lock invents a topic |
| `phase-appears-twice-in-one-phase-the-screen-would-show-it-twice` | validate.py | 868 | yes | mutation: M27 same protocol twice in a phase |
| `phase-unknown-protocol` | validate.py | 871 | yes | mutation: L05 slot points at nothing |
| `reference-only-must-carry-the-not-advice-tag` | validate.py | 852 | yes | fuzz: reference_only without the not_advice tag |
| `reference-only-must-have-a-null-anchor-so-no-scheduler-can-place-it` | validate.py | 691 | yes | mutation: L08 reference-only with anchor |
| `reference-only-must-have-a-null-window-min-so-no-scheduler-can-prompt-` | validate.py | 693 | yes | mutation: L07 reference-only with window |
| `reference-only-must-keep-if-missed-message-empty-there-is-nothing-to-h` | validate.py | 460 | yes | fuzz: reference_only given a message |
| `reference-only-must-not-carry-a-done-label-there-is-nothing-to-complet` | validate.py | 697 | yes | mutation: L09 reference-only with done label |
| `reference-only-must-set-practice-scheduled-to-false` | validate.py | 695 | yes | fuzz: reference_only marked scheduled |
| `reference-only-protocol-is-placed-in-the-day` | validate.py | 887 | yes | mutation: L06 reference-only scheduled |
| `schema-check-py-is-missing-so-the-data-is-not-checked-against-its-sche` | validate.py | 537 | no | fuzz: schema_check.py absent |
| `schema-enum-not-found-at` | validate.py | 570 | yes | fuzz: schema loses an enum |
| `schema-id-does-not-match-schema-version` | validate.py | 534 | yes | fuzz: bogus pattern at schema_version |
| `schema-must-be-a-closed-object-additionalproperties-false-or-a-key-not` | validate.py | 591 | yes | fuzz: schema reopens a closed object |
| `schema-properties-not-found-at` | validate.py | 583 | yes | fuzz: schema loses a properties block |
| `source-has-a-malformed-timestamp-expected-hh-mm-ss-with-hours-under-24` | validate.py | 808 | yes | fuzz: wrong type at protocols[0].sources[0].timestamps[0] |
| `source-timestamps-must-be-a-list` | validate.py | 804 | yes | fuzz: timestamps as a string |
| `source-without-date` | validate.py | 799 | yes | mutation: L04 episode without date |
| `sub-claim-repeats-the-entry-s-headline-claim-a-split-that-does-not-spl` | validate.py | 396 | yes | mutation: M47 sub-claim repeats the entry's headline |
| `window-is-the-app-s-construction-but-has-no-window-note` | validate.py | 725 | no | mutation: L18 constructed window no note |
| `anchor-not-declared-in-anchors` | validate.py | 700 | yes | unproven |
| `anytime-unknown-protocol` | validate.py | 883 | yes | unproven |
| `claim-tier-is-not-in-evidence-scale` | validate.py | 402 | yes | unproven |
| `claim-tiers-entry-has-no-claim-text` | validate.py | 394 | yes | unproven |
| `conflicts-with-but-does-not-list-a-one-way-edge-fires-from-one-side-on` | validate.py | 844 | yes | unproven |
| `contraindication-action-must-be-ask-a-clinician-or-skip` | validate.py | 834 | no | unproven |
| `contraindication-condition-is-not-in-condition-vocabulary` | validate.py | 829 | no | unproven |
| `contraindication-entry-is-expected-an-object` | validate.py | 826 | no | unproven |
| `contraindication-for-needs-a-note` | validate.py | 836 | no | unproven |
| `disclosure-for-is-characters-a-disclosure-is-a-sentence-not-a-checkbox` | validate.py | 230 | yes | unproven |
| `disclosure-for-must-list-the-topics-it-covers` | validate.py | 213 | yes | unproven |
| `disclosure-has-no-key` | validate.py | 208 | no | unproven |
| `disclosure-is-a-bare-string-it-must-be-an-object-with-a-key-or-nothing` | validate.py | 196 | no | unproven |
| `disclosure-topic-must-be-a-lower-case-token` | validate.py | 218 | yes | unproven |
| `disclosures-must-be-a-list` | validate.py | 191 | yes | unproven |
| `dose-basis-basis-not-allowed` | validate.py | 735 | no | unproven |
| `dose-basis-has-a-guard-without-a-reason` | validate.py | 746 | no | unproven |
| `dose-basis-is-expected-an-object` | validate.py | 732 | no | unproven |
| `dose-basis-names-an-unknown-field` | validate.py | 730 | no | unproven |
| `dose-basis-needs-a-note` | validate.py | 737 | no | unproven |
| `dose-basis-verified-is-but-its-guard-pins` | validate.py | 741 | no | unproven |
| `dose-summary-graded-is-expected-run-build-py` | validate.py | 933 | no | unproven |
| `dose-summary-groups-totals-but-numbers-are-graded-a-row-graded-without` | validate.py | 985 | no | unproven |
| `dose-summary-sentence-is-missing` | validate.py | 937 | no | unproven |
| `duplicate-paper-key` | validate.py | 782 | no | unproven |
| `duplicate-source-key-within-the-protocol` | validate.py | 816 | no | unproven |
| `entry-tier-is-but-its-strongest-sub-claim-is-a-claim-that-is-split-int` | validate.py | 413 | yes | unproven |
| `episode-source-with-no-timestamps` | validate.py | 801 | yes | unproven |
| `every-source-needs-a-key` | validate.py | 814 | no | unproven |
| `evidence-tier-not-in-evidence-scale` | validate.py | 763 | yes | unproven |
| `grades-duration-min-but-carries-no-duration` | validate.py | 717 | no | unproven |
| `id-lock-is-new-add-it-to-protocols-id-lock-json-deliberately` | validate.py | 913 | yes | unproven |
| `if-missed-action-is-it-must-name-what-to-offer-instead-or-none` | validate.py | 435 | no | unproven |
| `if-missed-may-not-carry-nothing-in-if-missed-may-place-a-protocol-in-t` | validate.py | 427 | yes | unproven |
| `if-missed-message-must-be-a-string` | validate.py | 444 | yes | unproven |
| `if-missed-must-be-an-object` | validate.py | 423 | yes | unproven |
| `if-the-requirement-really-changed-edit-papers-lock-json-in-the-same-co` | validate.py | 368 | yes | unproven |
| `minimal-day-reference-only-protocol-must-not-be-scheduled` | validate.py | 895 | yes | unproven |
| `missing-field` | validate.py | 670 | yes | unproven |
| `no-sources` | validate.py | 792 | yes | unproven |
| `no-window-min-so-neither-boundary-can-be-required` | validate.py | 688 | no | unproven |
| `not-byte-identical-to-its-canonical-form-first-difference-at-byte-a-wr` | validate.py | 632 | no | unproven |
| `optionality-not-in` | validate.py | 672 | yes | unproven |
| `paper-disclosure-topic-must-be-a-lower-case-token` | validate.py | 183 | yes | unproven |
| `paper-entry-is-expected-an-object` | validate.py | 158 | yes | unproven |
| `paper-has-a-malformed-doi` | validate.py | 171 | yes | unproven |
| `paper-has-an-empty-citation` | validate.py | 166 | yes | unproven |
| `paper-has-but-papers-lock-json-pins-the-lock-says-which-paper-the-id-m` | validate.py | 352 | yes | unproven |
| `paper-has-no-key-so-no-disclosure-can-name-it` | validate.py | 162 | no | unproven |
| `paper-key-must-be-lower-case-letters-digits-and-hyphens` | validate.py | 164 | no | unproven |
| `paper-requires-a-disclosure-covering-and-no-disclosure-naming-it-cover` | validate.py | 248 | yes | unproven |
| `papers-lock-json-bad-or-missing-id` | validate.py | 289 | yes | unproven |
| `papers-lock-json-duplicate-id` | validate.py | 292 | yes | unproven |
| `papers-lock-json-entry-carries-unknown-key-allowed-keys-are` | validate.py | 283 | no | unproven |
| `papers-lock-json-has-no-requires-field-every-paper-writes-one-and-when` | validate.py | 303 | no | unproven |
| `papers-lock-json-lists-which-no-entry-cites-dropping-a-paper-is-a-deli` | validate.py | 330 | yes | unproven |
| `papers-lock-json-row-uses-key-lock-rows-carry-id-rename-it-in-the-same` | validate.py | 277 | no | unproven |
| `papers-lock-json-topic-must-be-a-lower-case-token` | validate.py | 313 | yes | unproven |
| `phase-anchor-not-declared` | validate.py | 863 | yes | unproven |
| `phase-reference-only-protocol-must-not-be-scheduled` | validate.py | 876 | yes | unproven |
| `phase-role-not-in` | validate.py | 874 | yes | unproven |
| `practice-dose-basis-must-be-an-object-keyed-by-field` | validate.py | 710 | no | unproven |
| `practice-missing` | validate.py | 676 | yes | unproven |
| `reference-only-but-tier-is` | validate.py | 850 | yes | unproven |
| `reference-only-must-set-if-missed-action-to-none-found-a-reference-ent` | validate.py | 455 | yes | unproven |
| `scheduled-protocol-is-not-placed-anywhere-in-the-day` | validate.py | 902 | yes | unproven |
| `schema` | validate.py | 548 | no | unproven |
| `schema-document` | validate.py | 544 | no | unproven |
| `schema-enum-and-the-library-disagree-on` | validate.py | 574 | yes | unproven |
| `schema-properties-and-validate-py-disagree` | validate.py | 586 | yes | unproven |
| `source-kind-not-in` | validate.py | 795 | yes | unproven |
| `source-without-url` | validate.py | 797 | yes | unproven |
| `sub-claim-is-tiered-stronger-than-its-parent-a-part-cannot-outrank-the` | validate.py | 406 | yes | unproven |
| `variant-source-key-is-not-one-of-this-protocol-s-sources` | validate.py | 819 | no | unproven |
| `window-is-dose-is-set-but-window-min-is-ungraded` | validate.py | 722 | no | unproven |
| `window-min-must-be-start-end-with-start-end` | validate.py | 703 | yes | unproven |
