<!-- Adding or changing a plugin: fill in the first part. Anything else: delete it and use the second. -->

## The plugin

- **Id and address:** <!-- org.example.radio, https://example.org/radio-plugin/v1 -->
- [ ] New
- [ ] Changed: <!-- what, and why -->

**Where its songs come from**, and the page with the terms that allow it:
<!-- Every source, with a link to its documentation and to its terms or license. -->

- [ ] Official: only official, documented interfaces or public data, used as their terms say
- [ ] Unofficial: `"official": false`, with a `notice` of what can go wrong

**What the plugin keeps about the people who use it:** <!-- "Nothing" is the right answer for most. -->

**How to reach you if it stops working:** <!-- Your GitHub name is enough, if you read its notifications. -->

- [ ] `python3 tools/validate.py` finds no problem
- [ ] `python3 tools/conformance.py <address>` says ok
- [ ] When its source is down it answers an error or the last good list, never an empty or shorter playlist
- [ ] I ran `python3 tools/plugin_table.py`
- [ ] It is open source, and I control the domain (or the GitHub account) in its id

## Any other change

<!-- What changes, why, and how you tested it. -->

- [ ] `python3 -m unittest discover -s tests` passes

---

- [ ] I read [CONTRIBUTING.md](https://github.com/xlollx/trackhop-plugins/blob/main/CONTRIBUTING.md) and agree to the license it names
- [ ] No keys, tokens or anybody's personal data in the commits

<!-- Used an AI assistant? That's fine: say so here, and check that you understand and tested what it wrote. -->
