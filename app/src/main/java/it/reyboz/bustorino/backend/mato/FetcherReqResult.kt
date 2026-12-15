package it.reyboz.bustorino.backend.mato

import it.reyboz.bustorino.backend.Fetcher

data class FetcherReqResult<T>(
    val data: T,
    val fetcherResult: Fetcher.Result)