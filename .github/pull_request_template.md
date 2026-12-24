<!--
Two kinds of pull request use this template.

A change to the app, the docs or the CI answers the first four sections and deletes the data block.
A change to protocols/protocols.json keeps the data block as well: challenge_gate.py fails the pull request when
any of those four sections is missing or empty, and protocols/CHALLENGES.md says what a challenge has to contain.
-->

### What changed
<!-- One paragraph. What the diff does, and why. -->

### Proof
<!-- The command you ran and what it printed: gradle :core:test, gradle :app:testDebugUnitTest --tests "...", python3 protocols/tests/mutations.py. A test that would have failed before the change is the strongest proof there is. -->

### Screenshot, if this changes what the app shows
<!-- Attach the render for a UI change. Write "not a UI change" otherwise. -->

### Did this touch protocols/?
<!-- Yes or no. If yes, fill in the four sections below; if no, delete them. -->

---

### Claim challenged
<!-- The protocol id, for example light.morning, or "library" for a claim about the whole library. -->

### Rule under test
<!-- One id from the rules table in protocols/CHALLENGES.md, for example R7. -->

### Evidence
<!-- The source, with a DOI or a URL, and the tier you would give the claim. -->

### The change
<!-- Which field, from what to what. One change per pull request where you can. -->

### What I ran
<!-- python3 protocols/validate.py, python3 protocols/tests/mutations.py, python3 protocols/build.py --check -->
