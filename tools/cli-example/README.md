# HyperZebra command line example

A stack with its HyperZebraTalk tests, run without a window by `hz` — locally and on a CI server.

```
Inventory.hzb                     the stack (made by tests/HzCliTest.java: HzCliTest build <dir>)
tests/inventory.test.hts          its tests
.github/workflows/hz-test.yml     GitHub Actions: runs the tests on every push
```

## Run the tests

```bash
hz test
```

```
tests/inventory.test.hts
  PASS  testStartsEmpty (51 ms)
  PASS  testAddItem (6 ms)
  ...
OK: 10 passed, 0 failed, 0 errors, 0 skipped (0.09 s)
```

`hz` is in the top folder of every HyperZebra release (`hz.cmd` on Windows). The exit code is 0 when every test
passed, 1 otherwise, so a build stops on a failure. `--junit report.xml` also writes a JUnit report.

## Writing tests

A test file is a HyperZebraTalk script named `*.test.hts`. Each `on test…` handler is a test; `setUp` and `tearDown` run
around each one. A comment near the top names the stack:

```
-- @stack ../Inventory.hzb

on testAddItem
  addItem "plum", 4                       -- a handler of the stack's script
  assertEqual itemCount(), 1
  assertEqual line 1 of cd fld "Items", "plum" & tab & 4
end testAddItem
```

Every test opens the stack afresh (its openStack and openCard run), so tests never see each other's changes. The
stack file itself is never written: hz works on a copy.

Assertions: `assert`, `assertFalse`, `assertEqual`, `assertNotEqual`, `assertContains`, `assertNotContains`,
`assertMatches`, `assertError`, `fail`, `skip`. `respondWith "OK", "text"` answers the next answer or ask dialog;
`dialogLog()` and `messageLog()` return what was shown. A failure names the line of the test file:

```
  FAIL  testTotal (3 ms)
        the total: expected "3" but was "2"
        at tests/inventory.test.hts:42
          42 | assertEqual totalQuantity(), 3, "the total"
```

## Running a handler

```bash
hz run Inventory.hzb --handler addItem --arg plum --arg 5 --function totalQuantity
hz run Inventory.hzb --eval 'the number of cards'
hz run Inventory.hzb -e 'put the short name of this card' --json
```

`hz help` lists every option.
