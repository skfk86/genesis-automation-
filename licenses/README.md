# Third-party assets

- **Readex Pro** font (`app/src/main/res/font/readex_*.ttf`), Copyright 2021 The Readex Pro Project Authors,
  licensed under the SIL Open Font License 1.1: https://openfontlicense.org/open-font-license-official-text/

# Libraries and data sources (0.29)

- **adhan-java** 1.2.1 (prayer times computed on the phone), MIT License, Batoul Apps:
  https://github.com/batoulapps/adhan-java
- **Weather data**: MET Norway Locationforecast API, data under CC BY 4.0 / NLOD; free including
  commercial use, with an identifying User-Agent. Shown to the user as «بيانات الطقس من MET Norway».
  https://api.met.no/doc/TermsOfService
- **Exchange rates**: ExchangeRate-API open access endpoint (open.er-api.com), no key, updated daily,
  attribution required: «الأسعار من ExchangeRate-API». https://www.exchangerate-api.com/docs/free
- **Free AI**: OpenRouter sign-in for apps (OAuth PKCE) and its free models router `openrouter/free`.
  https://openrouter.ai/docs/guides/overview/auth/oauth
- **Keyless emergency AI (off by default)**: Pollinations text API. https://pollinations.ai

# Open-source work used in the memory and phone operator (0.36)

- **Apache Lucene** `ArabicStemmer` (Apache License 2.0, Copyright The Apache Software Foundation): ported to Kotlin and
  changed in `extensions/.../ArabicStem.kt`. License text: https://www.apache.org/licenses/LICENSE-2.0
  NOTICE: "Apache Lucene. Copyright 2001-2022 The Apache Software Foundation. This product includes software developed at
  The Apache Software Foundation (http://www.apache.org/)." https://github.com/apache/lucene
- Ideas only, no code copied: per-app guides from **Mobilerun** (MIT, https://github.com/droidrun/mobilerun), correcting old
  facts from **mem0** (Apache 2.0, https://github.com/mem0ai/mem0), tips learned from finished tasks from the
  **Mobile-Agent-E** paper (https://arxiv.org/abs/2501.11733).
