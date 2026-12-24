# Reading a pull request's state without lying to yourself

Two ways of asking GitHub about a pull request return something that looks like an answer and is not.
Both were hit on 24 December 2026, and both are the kind of wrong that reads as a measurement.

## `merged` is not in the list response

Listing pull requests and reading a `merged` field off each one returns **false for every pull
request, always**. Measured across 165 pull requests in three repositories: zero true. That included
`pypdf#4649`, which is merged on `main` as `5f5074a4` with the subject ending `(#4649)`.

The list endpoint does not report merge state. `merged` exists on the single-pull-request resource,
and it is `merged_at` that carries the timestamp. A field that is absent and a field that is `false`
are the same thing to a naive mapping, and the result is a constant dressed as a fact.

**What to use instead**, in order of how much they prove:

1. The commit on the default branch whose subject ends `(#N)`. That is the merge, and it is the thing
   you verify against anyway.
2. `GET /repos/{owner}/{repo}/pulls/{N}` and read `merged_at`. Non-null means merged, and it carries
   when.
3. `state: closed` alone means nothing: a closed pull request may be merged or abandoned.

The three ways the constant goes wrong are all expensive: re-pushing a branch that already landed,
opening a duplicate pull request, and telling someone a merge did not happen when it did.

## A body read through a list endpoint can be truncated

A body pulled from a list response can stop before the end of the real body. In the same sample, one
body stopped before a required disclosure section that the actual body carries, and the truncated read
nearly produced a report that the disclosure was missing.

So: never conclude a section is absent from a body you read through a listing. Read the single pull
request, or check for a section you know sits near the top, and say which one you read.

## The general rule

A field that is constant across every sample is not evidence about any one of them. If a check has
never once returned the other value, it is not a check: it is a constant, and the thing to do is find
out what it actually measures before quoting it.
