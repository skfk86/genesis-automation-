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

# Open-source work used in the web operator, research and small apps (0.38)

- **page-agent** `@page-agent/page-controller` 1.12.4 (MIT License, Copyright (c) 2026 SimonLuvRamen, Copyright (c) 2026 Alibaba
  Group Holding Limited), https://github.com/alibaba/page-agent: reads a page as numbered elements and presses them. Shipped as
  `app/src/main/assets/web/page-controller.js`, built by `scripts/web/build-page-controller.sh`; its DOM reader comes from
  **browser-use** (MIT License, Copyright (c) 2024 Gregor Zunic), https://github.com/browser-use/browser-use.
  License texts: `licenses/page-agent/`, also inside the app in `assets/web/`.
- Ideas only, no code copied: research in steps with a source on every fact from **GPT Researcher** (Apache 2.0,
  https://github.com/assafelovic/gpt-researcher), small HTML skills in a closed box from **Google AI Edge Gallery** (Apache 2.0,
  https://github.com/google-ai-edge/gallery), find/replace edit blocks from **Aider** (Apache 2.0, https://github.com/Aider-AI/aider).
