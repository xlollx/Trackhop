package com.xlollx.songport.ytmbridge

/**
 * Full texts of the Amazon Music player's GraphQL operations, for the ones whose persisted query
 * Amazon may forget. The player's Apollo client sends a query as its hash only; when Amazon answers
 * PERSISTED_QUERY_NOT_FOUND it sends the same request again with the text (Apollo's automatic
 * persisted queries), and [AmazonClient] does the same.
 *
 * Each text is the player's own document (dragonfly bundle on the player's CDN, November 2026; the
 * likes and the library's lists from the web-hornet one that signed-in accounts get, December 2026)
 * printed as the player sends it: graphql-js print(), `__typename` added to every selection set
 * but the operation's (Apollo's cache does it), fields marked `@localOnly` left out (the player
 * strips them), fields marked `@client` left out (Apollo answers them locally). Its hash is the
 * SHA-256 of the text, exactly as written: not a character may change.
 */
internal object AmazonQueries {
    /** Takes entries out of a playlist (`RemoveTracksDocument`, December 2026). Variables: playlistId, entryIds (each entry's cursor without its index). */
    const val REMOVE_TRACKS_HASH = "87723ab6297ea3c3eb6ab67dbb04b5d8827b597260e02c63cd8f12a13dfb4274"
    val REMOVE_TRACKS: String = """mutation removeTracks(${'$'}playlistId: String!, ${'$'}entryIds: [String]) {
  removeTracks(playlistId: ${'$'}playlistId, entryIds: ${'$'}entryIds) {
    id
    __typename
  }
}"""

    /** The search page's "Songs" results (`SearchTracksResultDocument`). Variables: query, nextPageToken. */
    const val SEARCH_TRACKS_RESULT_HASH = "497c73d052acd7e258f42a1a1cd868e8c143882fafb2c09492aa0fe583b03c6a"
    val SEARCH_TRACKS_RESULT: String = """query searchTracksResult(${'$'}query: String!, ${'$'}nextPageToken: String) {
  searchTracks(
    searchOptions: {searchFilters: [{query: ${'$'}query}], searchType: "personalized", token: ${'$'}nextPageToken}
  ) {
    edgeCount
    edges {
      node {
        uri
        ...bauhausItemTrack
        __typename
      }
      __typename
    }
    pageInfo {
      hasNextPage
      token
      __typename
    }
    __typename
  }
}

fragment itemConverterTrackImage on Track {
  images {
    url
    height
    width
    __typename
  }
  __typename
}

fragment playCapabilityTrack on Track {
  id
  eligibility {
    playbackSubscriptionTiers
    playback {
      canPlayOnDemand
      shuffleType
      __typename
    }
    __typename
  }
  __typename
}

fragment playbackIndicatorCapabilityTrack on Track {
  id
  ...playCapabilityTrack
  __typename
}

fragment itemConverterTrackEqualizer on Track {
  playParams {
    id
    containerId
    __typename
  }
  __typename
}

fragment itemConverterTrackImagery on Track {
  ...itemConverterTrackImage
  ...playbackIndicatorCapabilityTrack
  ...itemConverterTrackEqualizer
  __typename
}

fragment itemConverterTrackLabelReleaseDate on Track {
  releaseDate
  __typename
}

fragment itemConverterTrackLabelTrending on Track {
  isTrending
  __typename
}

fragment itemConverterTrackPrimaryText on Track {
  shortTitle
  __typename
}

fragment itemConverterTrackPrimaryTextInlineBadgeExplicit on Track {
  parentalSettings {
    hasExplicitLanguage
    __typename
  }
  __typename
}

fragment itemConverterTrackSecondaryText on Track {
  contributingArtists {
    concatenatedName
    __typename
  }
  __typename
}

fragment itemTrackDownload on Track {
  __typename
}

fragment itemConverterTrackDownloadStatusIndicator on Track {
  ...itemTrackDownload
  __typename
}

fragment badgesCapabilityTrack on Track {
  id
  hasLyrics
  audioQualities
  ...playCapabilityTrack
  __typename
}

fragment itemConverterTrackBadges on Track {
  ...badgesCapabilityTrack
  __typename
}

fragment itemTrackPlayback on Track {
  id
  playParams {
    id
    containerId
    selections
    __typename
  }
  title
  mediaType
  localAsin
  album {
    id
    title
    images {
      height
      width
      url
      __typename
    }
    contributingArtists {
      edges {
        role
        node {
          id
          name
          __typename
        }
        __typename
      }
      __typename
    }
    audioQualities
    __typename
  }
  contributingArtists {
    edges {
      role
      node {
        id
        name
        __typename
      }
      __typename
    }
    __typename
  }
  parentalSettings {
    hasExplicitLanguage
    __typename
  }
  eligibility {
    playbackSubscriptionTiers
    playback {
      canPlayOnDemand
      shuffleType
      __typename
    }
    __typename
  }
  audioQualities
  playbackInformation(drmType: "WIDEVINE") {
    videoId
    __typename
  }
  hasLyrics
  duration
  __typename
}

fragment useLikeActionOnTrack on Track {
  id
  playParams {
    id
    __typename
  }
  ...itemTrackPlayback
  __typename
}

fragment itemTrackUiClickEntityContext on Track {
  id
  title
  mediaType
  __typename
  playParams {
    id
    __typename
  }
}

fragment itemConverterTrackOnClickPlayback on Track {
  ...itemTrackPlayback
  ...playCapabilityTrack
  ...itemTrackUiClickEntityContext
  __typename
}

fragment trackAlbumMetadata on Track {
  album {
    id
    title
    images {
      height
      width
      url
      __typename
    }
    contributingArtists {
      edges {
        role
        node {
          id
          name
          __typename
        }
        __typename
      }
      __typename
    }
    __typename
  }
  __typename
}

fragment itemConverterTrackPrefetch on Track {
  eligibility {
    playbackSubscriptionTiers
    __typename
  }
  ...trackAlbumMetadata
  __typename
}

fragment bauhausItemTrack on Track {
  id
  ...itemConverterTrackImagery
  ...itemConverterTrackLabelReleaseDate
  ...itemConverterTrackLabelTrending
  ...itemConverterTrackPrimaryText
  ...itemConverterTrackPrimaryTextInlineBadgeExplicit
  ...itemConverterTrackSecondaryText
  ...itemConverterTrackDownloadStatusIndicator
  ...itemConverterTrackBadges
  ...useLikeActionOnTrack
  ...itemConverterTrackOnClickPlayback
  ...itemConverterTrackPrefetch
  title
  contributingArtists {
    edges {
      node {
        id
        name
        __typename
      }
      role
      __typename
    }
    __typename
  }
  __typename
}"""

    /**
     * The search page's "Albums" results (`SearchAlbumsResultDocument`). Variables: query, nextPageToken.
     * The player's document marks three fields @client (download status, library state, like state):
     * Apollo leaves them out before sending, and a fragment left with only `__typename`
     * (itemAlbumDownload, itemConverterAlbumLibraryState) goes with its spreads.
     */
    const val SEARCH_ALBUMS_RESULT_HASH = "a81290f212b38f48b599e9789d8d712e7dd1bfcb95cdcc3777d38af50628aa2a"
    val SEARCH_ALBUMS_RESULT: String = """query searchAlbumsResult(${'$'}query: String!, ${'$'}nextPageToken: String) {
  searchAlbums(
    searchOptions: {searchFilters: [{query: ${'$'}query}], token: ${'$'}nextPageToken}
  ) {
    edgeCount
    edges {
      node {
        uri
        ...bauhausItemAlbum
        __typename
      }
      __typename
    }
    pageInfo {
      hasNextPage
      token
      __typename
    }
    __typename
  }
}

fragment itemConverterAlbumImage on Album {
  images {
    url
    height
    width
    __typename
  }
  __typename
}

fragment playCapabilityAlbum on Album {
  id
  eligibility {
    playback {
      canPlayOnDemand
      shuffleType
      __typename
    }
    __typename
  }
  __typename
}

fragment playbackIndicatorCapabilityAlbum on Album {
  id
  ...playCapabilityAlbum
  __typename
}

fragment itemConverterAlbumEqualizer on Album {
  playParams {
    id
    containerId
    __typename
  }
  __typename
}

fragment itemConverterAlbumImagery on Album {
  ...itemConverterAlbumImage
  ...playbackIndicatorCapabilityAlbum
  ...itemConverterAlbumEqualizer
  __typename
}

fragment itemConverterAlbumLabelReleaseDate on Album {
  releaseDate
  __typename
}

fragment itemConverterAlbumPrimaryText on Album {
  title
  __typename
}

fragment itemConverterAlbumPrimaryTextInlineBadgeExplicit on Album {
  parentalSettings {
    hasExplicitLanguage
    __typename
  }
  __typename
}

fragment itemConverterAlbumSecondaryTextArtistName on Album {
  contributingArtists {
    concatenatedName
    __typename
  }
  __typename
}

fragment itemConverterAlbumSecondaryTextFormatAndReleaseDate on Album {
  format
  releaseDate
  __typename
}

fragment itemConverterAlbumSecondaryTextArtistAndReleaseDate on Album {
  ...itemConverterAlbumSecondaryTextArtistName
  releaseDate
  __typename
}

fragment itemConverterAlbumDownloadStatusIndicator on Album {
  __typename
}

fragment badgesCapabilityAlbum on Album {
  id
  ...playCapabilityAlbum
  eligibility {
    playback {
      canPlayOnDemand
      __typename
    }
    __typename
  }
  audioQualities
  __typename
}

fragment itemConverterAlbumBadges on Album {
  ...badgesCapabilityAlbum
  __typename
}

fragment itemConverterAlbumBadgeEligibility on Album {
  ...playCapabilityAlbum
  __typename
}

fragment itemAlbumUiClickEntityContext on Album {
  id
  title
  __typename
}

fragment itemConverterAlbumOnClickNavigation on Album {
  id
  ...itemAlbumUiClickEntityContext
  __typename
}

fragment itemAlbumPlayback on Album {
  playParams {
    id
    containerId
    selections
    __typename
  }
  __typename
}

fragment itemConverterAlbumOnClickPlayback on Album {
  id
  ...itemAlbumPlayback
  ...playCapabilityAlbum
  ...itemAlbumUiClickEntityContext
  __typename
}

fragment useLikeActionOnAlbum on Album {
  id
  title
  releaseDate
  contributingArtists {
    edges {
      role
      node {
        id
        name
        __typename
      }
      __typename
    }
    __typename
  }
  playParams {
    id
    __typename
  }
  __typename
}

fragment bauhausItemAlbum on Album {
  id
  ...itemConverterAlbumImagery
  ...itemConverterAlbumLabelReleaseDate
  ...itemConverterAlbumPrimaryText
  ...itemConverterAlbumPrimaryTextInlineBadgeExplicit
  ...itemConverterAlbumSecondaryTextArtistName
  ...itemConverterAlbumSecondaryTextFormatAndReleaseDate
  ...itemConverterAlbumSecondaryTextArtistAndReleaseDate
  ...itemConverterAlbumDownloadStatusIndicator
  ...itemConverterAlbumBadges
  ...itemConverterAlbumBadgeEligibility
  ...itemConverterAlbumOnClickNavigation
  ...itemConverterAlbumOnClickPlayback
  ...useLikeActionOnAlbum
  __typename
}"""

    /**
     * The search page's "Artists" results (`SearchArtistsResultDocument`). Variables: query, nextPageToken.
     * Printed by scripts/amazon_queries.py from the player of November 2026.
     */
    const val SEARCH_ARTISTS_RESULT_HASH = "fcc1f3af13c13e10829a800f547972716ecb533316982a3033d15b46f1b0beca"
    val SEARCH_ARTISTS_RESULT: String = """query searchArtistsResult(${'$'}query: String!, ${'$'}nextPageToken: String) {
  searchArtists(
    searchOptions: {searchFilters: [{query: ${'$'}query}], token: ${'$'}nextPageToken}
  ) {
    edgeCount
    edges {
      node {
        uri
        ...bauhausItemArtist
        __typename
      }
      __typename
    }
    pageInfo {
      hasNextPage
      token
      __typename
    }
    __typename
  }
}

fragment itemConverterArtistImage on Artist {
  images {
    url
    imageType
    width
    height
    __typename
  }
  __typename
}

fragment itemConverterArtistEqualizer on Artist {
  playParams {
    id
    __typename
  }
  __typename
}

fragment itemConverterArtistImagery on Artist {
  ...itemConverterArtistImage
  ...itemConverterArtistEqualizer
  __typename
}

fragment itemConverterArtistPrimaryText on Artist {
  name
  __typename
}

fragment itemConverterArtistSecondaryText on Artist {
  fanContext {
    fanRank
    __typename
  }
  __typename
}

fragment itemArtistUiClickEntityContext on Artist {
  id
  name
  __typename
}

fragment itemConverterArtistOnClickNavigation on Artist {
  id
  ...itemArtistUiClickEntityContext
  __typename
}

fragment itemArtistPlayback on Artist {
  id
  playParams {
    id
    selections
    __typename
  }
  __typename
}

fragment itemConverterArtistOnClickPlayback on Artist {
  id
  ...itemArtistPlayback
  ...itemArtistUiClickEntityContext
  __typename
}

fragment bauhausItemArtist on Artist {
  id
  ...itemConverterArtistImagery
  ...itemConverterArtistPrimaryText
  ...itemConverterArtistSecondaryText
  ...itemConverterArtistOnClickNavigation
  ...itemConverterArtistOnClickPlayback
  __typename
}"""

    /** The heart on a song (web-hornet player 1.207, December 2026). Variables: trackId, likeState ("LIKE" or
     * "NEUTRAL"; an album's says "POSITIVE"), isAuthenticated. Printed by scripts/amazon_hornet_queries.py, as are the four below. */
    const val LIKE_TRACK_HASH = "f1c210f04bff95d246ac5883e0bc3349b8cc9b05067230cf7b01c1c7df402c94"
    val LIKE_TRACK: String = """mutation likeTrack(${'$'}likeState: String, ${'$'}trackId: String!, ${'$'}isAuthenticated: Boolean!) {
  setTrackLikeState(likeState: ${'$'}likeState, trackId: ${'$'}trackId) {
    track {
      ...toggleTrackLike
      __typename
    }
    __typename
  }
}

fragment toggleTrackLike on Track {
  __typename
  id
  uri
  likesContext @include(if: ${'$'}isAuthenticated) {
    state
    __typename
  }
}"""

    /** The heart on an album. Variables: albumId, likeState ("POSITIVE" or "NEUTRAL"), isAuthenticated. */
    const val LIKE_ALBUM_HASH = "fa2452606c04ef941d892c890d4dc9b0025071dd0801b55026a3981b13140de6"
    val LIKE_ALBUM: String = """mutation setAlbumLikeState(${'$'}albumId: String!, ${'$'}isAuthenticated: Boolean!, ${'$'}likeState: String) {
  setAlbumLikeState(likeState: ${'$'}likeState, albumId: ${'$'}albumId) {
    edges {
      node {
        ...toggleAlbumLike
        __typename
      }
      __typename
    }
    __typename
  }
}

fragment toggleAlbumLike on Album {
  id
  __typename
  uri
  likesContext @include(if: ${'$'}isAuthenticated) {
    state
    __typename
  }
}"""

    /** Follows or unfollows an artist. Variables: artistId, isFollowing (the state before), isAuthenticated. */
    const val TOGGLE_FOLLOW_HASH = "9df6e7bd24fccf6f7a626ab512f43d696b8ee8b6221050f5c4374b374c20d237"
    val TOGGLE_FOLLOW: String = """mutation toggleFollowArtist(${'$'}artistId: String!, ${'$'}isAuthenticated: Boolean!, ${'$'}isFollowing: Boolean!) {
  followArtist(id: ${'$'}artistId) @skip(if: ${'$'}isFollowing) {
    artist {
      ...toggleArtistFollow
      __typename
    }
    __typename
  }
  unfollowArtist(id: ${'$'}artistId) @include(if: ${'$'}isFollowing) {
    artist {
      ...toggleArtistFollow
      __typename
    }
    __typename
  }
}

fragment toggleArtistFollow on Artist {
  __typename
  id
  uri
  followsContext @include(if: ${'$'}isAuthenticated) {
    isFollowed
    __typename
  }
}"""

    /** Library › Albums. Variables: firstLimit, afterCursor, isAuthenticated. No release date, which the November one had. */
    const val LIKED_ALBUMS_HASH = "52fadae5aeec7e4bdd93cfbe1be3670cf0be3ba32f600ae1caf84f665f351c9a"
    val LIKED_ALBUMS: String = """query LikedAlbumsPage(${'$'}firstLimit: Float, ${'$'}afterCursor: String, ${'$'}isAuthenticated: Boolean!) {
  user {
    id
    likedAlbums(limit: ${'$'}firstLimit, cursor: ${'$'}afterCursor) {
      edges {
        node {
          ...AlbumVerticalItem
          likesContext {
            state
            __typename
          }
          __typename
        }
        __typename
      }
      pageInfo {
        ...UsePaginationQueryPageInfo
        __typename
      }
      __typename
    }
    __typename
  }
}

fragment AlbumVerticalItem on Album {
  id
  __typename
  contributingArtists {
    ...ArtistsConnectionContributingArtistsLabel
    __typename
  }
  ...AlbumVerticalItemContent
}

fragment AlbumVerticalItemContent on Album {
  id
  title
  __typename
  images {
    ...TileSquareImage
    __typename
  }
  contributingArtists {
    ...ViewPrimaryArtistMenuItem
    __typename
  }
  ...AlbumPlayPauseButton
  ...AlbumVerticalItemMetadata
  ...AlbumLink
  ...ToggleLikeAlbumMenuItem
  ...QueueNextAlbumMenuItem
  ...ShareAlbumMenuItem
  ...AddAlbumToEndOfQueueMenuItem
  ...PlayAlbumAsStationMenuItem
}

fragment TileSquareImage on Image {
  id
  url
  width
  height
  imageType
  __typename
}

fragment ViewPrimaryArtistMenuItem on ArtistConnection {
  ...PrimaryArtistConnectionLink
  edges {
    node {
      __typename
      id
      uri
      name
    }
    role
    __typename
  }
  __typename
}

fragment PrimaryArtistConnectionLink on ArtistConnection {
  edges {
    node {
      ...ArtistLink
      __typename
    }
    role
    __typename
  }
  __typename
}

fragment ArtistLink on Artist {
  __typename
  id
  uri
  ...getPathForArtist
}

fragment getPathForArtist on Artist {
  id
  __typename
  name
  url
}

fragment AlbumVerticalItemMetadata on Album {
  id
  __typename
  ...AlbumTitleLabel
}

fragment AlbumTitleLabel on Album {
  __typename
  id
  title
  ...AlbumExplicitBadge
  ...AlbumLink
}

fragment AlbumExplicitBadge on Album {
  id
  __typename
  parentalSettings {
    hasExplicitLanguage
    __typename
  }
}

fragment AlbumLink on Album {
  __typename
  id
  uri
  ...getPathForAlbum
}

fragment getPathForAlbum on Album {
  id
  __typename
  url
}

fragment AlbumPlayPauseButton on Album {
  __typename
  id
  uri
  playParams {
    id
    selections
    __typename
  }
  ...playAlbum
  ...useAlbumPlayPauseIcon
}

fragment playAlbum on Album {
  __typename
  id
  uri
  playParams {
    id
    selections
    __typename
  }
}

fragment useAlbumPlayPauseIcon on Album {
  __typename
  id
  uri
  playParams {
    ...shouldDisplayAugmentedShufflePlayButton
    __typename
  }
}

fragment shouldDisplayAugmentedShufflePlayButton on PlayParams {
  id
  __typename
  selections
}

fragment ToggleLikeAlbumMenuItem on Album {
  __typename
  id
  title
  likesContext {
    state
    __typename
  }
  ...toggleAlbumLike
}

fragment toggleAlbumLike on Album {
  id
  __typename
  uri
  likesContext @include(if: ${'$'}isAuthenticated) {
    state
    __typename
  }
}

fragment QueueNextAlbumMenuItem on Album {
  __typename
  id
  title
  ...queueNextAlbum
}

fragment queueNextAlbum on Album {
  id
  __typename
  uri
  playParams {
    id
    selections
    __typename
  }
}

fragment ShareAlbumMenuItem on Album {
  __typename
  id
  title
  url
  ...shareAlbum
}

fragment shareAlbum on Album {
  __typename
  id
  url
  uri
  images {
    ...SquareImage
    __typename
  }
  title
}

fragment SquareImage on Image {
  url
  width
  height
  imageType
  __typename
}

fragment AddAlbumToEndOfQueueMenuItem on Album {
  __typename
  id
  title
  ...addAlbumToEndOfQueue
}

fragment addAlbumToEndOfQueue on Album {
  id
  __typename
  uri
  playParams {
    id
    selections
    __typename
  }
}

fragment PlayAlbumAsStationMenuItem on Album {
  __typename
  id
  ...playAlbum
}

fragment ArtistsConnectionContributingArtistsLabel on ArtistConnection {
  ...getConcatenatedArtistsName
  edges {
    role
    node {
      ...ArtistNameLabel
      __typename
    }
    __typename
  }
  __typename
}

fragment ArtistNameLabel on Artist {
  __typename
  id
  name
  ...ArtistLink
}

fragment getConcatenatedArtistsName on ArtistConnection {
  edges {
    role
    node {
      name
      __typename
    }
    __typename
  }
  __typename
}

fragment UsePaginationQueryPageInfo on PageInfo {
  hasNextPage
  endCursor
  token
  hasPreviousPage
  startCursor
  __typename
}"""

    /** Library › Artists. Variables: firstLimit, afterCursor, isAuthenticated, sortBy (left out here). */
    const val FOLLOWED_ARTISTS_HASH = "4b4bfab21ee1eee0c9b3a8757450a62e3f34f15f1f4234cc25adb51592485967"
    val FOLLOWED_ARTISTS: String = """query LibraryArtistsPage(${'$'}firstLimit: Float, ${'$'}afterCursor: String, ${'$'}isAuthenticated: Boolean!, ${'$'}sortBy: String) {
  user {
    id
    likedArtists(limit: ${'$'}firstLimit, cursor: ${'$'}afterCursor, sortBy: ${'$'}sortBy) {
      edges {
        ...LikedArtistEdgeEntityContextProvider
        node {
          ...ArtistVerticalItem
          followsContext {
            isFollowed
            __typename
          }
          __typename
        }
        __typename
      }
      pageInfo {
        ...UsePaginationQueryPageInfo
        __typename
      }
      __typename
    }
    __typename
  }
}

fragment ArtistVerticalItem on Artist {
  id
  __typename
  name
  ...ArtistNameLabel
  ...ArtistTileSquareImage
  ...ArtistPlayPauseButton
  ...ArtistLink
  ...ShareArtistMenuItem
  ...ToggleFollowArtistMenuItem
  ...PlayArtistAsStationMenuItem
}

fragment ArtistNameLabel on Artist {
  __typename
  id
  name
  ...ArtistLink
}

fragment ArtistLink on Artist {
  __typename
  id
  uri
  ...getPathForArtist
}

fragment getPathForArtist on Artist {
  id
  __typename
  name
  url
}

fragment ArtistTileSquareImage on Artist {
  id
  __typename
  images {
    ...TileSquareImage
    __typename
  }
}

fragment TileSquareImage on Image {
  id
  url
  width
  height
  imageType
  __typename
}

fragment ArtistPlayPauseButton on Artist {
  __typename
  id
  uri
  playParams {
    id
    selections
    __typename
  }
  ...playArtist
  ...useArtistPlayPauseIcon
}

fragment playArtist on Artist {
  __typename
  id
  uri
  playParams {
    id
    selections
    __typename
  }
}

fragment useArtistPlayPauseIcon on Artist {
  __typename
  id
  uri
  playParams {
    ...shouldDisplayAugmentedShufflePlayButton
    __typename
  }
}

fragment shouldDisplayAugmentedShufflePlayButton on PlayParams {
  id
  __typename
  selections
}

fragment ShareArtistMenuItem on Artist {
  __typename
  id
  name
  url
  ...shareArtist
}

fragment shareArtist on Artist {
  __typename
  id
  url
  uri
  images {
    ...SquareImage
    __typename
  }
  name
}

fragment SquareImage on Image {
  url
  width
  height
  imageType
  __typename
}

fragment ToggleFollowArtistMenuItem on Artist {
  __typename
  id
  name
  followsContext {
    isFollowed
    __typename
  }
  ...toggleArtistFollow
}

fragment toggleArtistFollow on Artist {
  __typename
  id
  uri
  followsContext @include(if: ${'$'}isAuthenticated) {
    isFollowed
    __typename
  }
}

fragment PlayArtistAsStationMenuItem on Artist {
  __typename
  id
  ...playArtist
}

fragment LikedArtistEdgeEntityContextProvider on LikedArtistEdge {
  node {
    ...getArtistNodeEntityContext
    __typename
  }
  metricId
  __typename
}

fragment getArtistNodeEntityContext on Artist {
  id
  __typename
  uri
}

fragment UsePaginationQueryPageInfo on PageInfo {
  hasNextPage
  endCursor
  token
  hasPreviousPage
  startCursor
  __typename
}"""

    /** Library › Purchased. Variables: firstLimit, afterCursor, isAuthenticated. The player's text of December 2026, not the one of the hash asked first. */
    const val PURCHASED_HASH = "fd9a62b436aa3683a3a42f1acd726dacf09c98b7917409165516c7c30e3d58de"
    val PURCHASED: String = """query LibraryPurchasedPageQuery(${'$'}firstLimit: Float, ${'$'}afterCursor: String, ${'$'}isAuthenticated: Boolean!) {
  user {
    purchased(limit: ${'$'}firstLimit, cursor: ${'$'}afterCursor) {
      edges {
        id
        node {
          ...TrackListItem
          __typename
        }
        __typename
      }
      pageInfo {
        ...UsePaginationQueryPageInfo
        __typename
      }
      __typename
    }
    __typename
  }
}

fragment TrackListItem on Track {
  id
  __typename
  title
  contributingArtists {
    ...getConcatenatedArtistsName
    ...ArtistsConnectionContributingArtistsLabel
    __typename
  }
  ...TrackThumbnail
  playParams {
    id
    selections
    __typename
  }
  parentalSettings {
    hasExplicitLanguage
    __typename
  }
  album {
    id
    ...AlbumTitleLabel
    __typename
  }
  ...TrackDurationLabel
  ...playTrack
  ...TrackIndexLabel
  ...TrackAudioQualityBadges
  ...TrackTitleLabel
  ...TrackLikeIconButton
  ...TrackNodeEntityContextProvider
  ...TrackListItemOverflowMenu
  ...classifyTrackEligibility
}

fragment ArtistsConnectionContributingArtistsLabel on ArtistConnection {
  ...getConcatenatedArtistsName
  edges {
    role
    node {
      ...ArtistNameLabel
      __typename
    }
    __typename
  }
  __typename
}

fragment ArtistNameLabel on Artist {
  __typename
  id
  name
  ...ArtistLink
}

fragment ArtistLink on Artist {
  __typename
  id
  uri
  ...getPathForArtist
}

fragment getPathForArtist on Artist {
  id
  __typename
  name
  url
}

fragment getConcatenatedArtistsName on ArtistConnection {
  edges {
    role
    node {
      name
      __typename
    }
    __typename
  }
  __typename
}

fragment TrackThumbnail on Track {
  __typename
  id
  mediaType
  images {
    ...Thumbnail
    __typename
  }
}

fragment Thumbnail on Image {
  id
  url
  width
  imageType
  __typename
}

fragment TrackIndexLabel on Track {
  __typename
  id
  trackNumber
  ...useTrackPlayPauseIcon
}

fragment useTrackPlayPauseIcon on Track {
  __typename
  id
  playParams {
    selections
    ...shouldDisplayAugmentedShufflePlayButton
    __typename
  }
}

fragment shouldDisplayAugmentedShufflePlayButton on PlayParams {
  id
  __typename
  selections
}

fragment TrackDurationLabel on Track {
  id
  __typename
  duration
}

fragment playTrack on Track {
  __typename
  id
  uri
  mediaType
  previewUrl
  playbackInformation {
    videoId
    __typename
  }
  playParams {
    id
    containerIds
    selections
    ...willPlayAugmentedShuffle
    __typename
  }
  ...classifyTrackEligibility
  ...activateTrackPlaybackFallback
  ...shouldShowSignedOutVideoModal
}

fragment classifyTrackEligibility on Track {
  id
  __typename
  mediaType
  playParams {
    id
    selections
    __typename
  }
  eligibility {
    playbackSubscriptionTiers
    __typename
  }
}

fragment activateTrackPlaybackFallback on Track {
  id
  __typename
  uri
  mediaType
  title
  contributingArtists {
    ...getConcatenatedArtistsName
    __typename
  }
  images {
    ...TileRectangleImage
    __typename
  }
  ...classifyTrackEligibility
}

fragment TileRectangleImage on Image {
  id
  url
  width
  height
  imageType
  __typename
}

fragment willPlayAugmentedShuffle on PlayParams {
  id
  __typename
  selections
}

fragment shouldShowSignedOutVideoModal on Track {
  id
  __typename
  mediaType
}

fragment TrackAudioQualityBadges on Track {
  id
  __typename
  audioQualities
  hasLyrics
}

fragment TrackTitleLabel on Track {
  __typename
  id
  title
  ...TrackExplicitBadge
  ...TrackLink
}

fragment TrackExplicitBadge on Track {
  id
  __typename
  parentalSettings {
    hasExplicitLanguage
    __typename
  }
}

fragment TrackLink on Track {
  __typename
  id
  uri
  mediaType
  parentalSettings {
    hasExplicitLanguage
    __typename
  }
  ...getPathForTrack
  ...playTrack
}

fragment getPathForTrack on Track {
  id
  __typename
}

fragment AlbumTitleLabel on Album {
  __typename
  id
  title
  ...AlbumExplicitBadge
  ...AlbumLink
}

fragment AlbumExplicitBadge on Album {
  id
  __typename
  parentalSettings {
    hasExplicitLanguage
    __typename
  }
}

fragment AlbumLink on Album {
  __typename
  id
  uri
  ...getPathForAlbum
}

fragment getPathForAlbum on Album {
  id
  __typename
  url
}

fragment TrackLikeIconButton on Track {
  __typename
  ...useToggleTrackLikeWithToasts
  id
  title
  likesContext @include(if: ${'$'}isAuthenticated) {
    state
    __typename
  }
}

fragment useToggleTrackLikeWithToasts on Track {
  __typename
  id
  likesContext @include(if: ${'$'}isAuthenticated) {
    state
    __typename
  }
  ...toggleTrackLike
}

fragment toggleTrackLike on Track {
  __typename
  id
  uri
  likesContext @include(if: ${'$'}isAuthenticated) {
    state
    __typename
  }
}

fragment TrackNodeEntityContextProvider on Track {
  ...getTrackNodeEntityContext
  __typename
}

fragment getTrackNodeEntityContext on Track {
  id
  __typename
  uri
}

fragment TrackListItemOverflowMenu on Track {
  id
  __typename
  mediaType
  title
  album {
    id
    ...ViewAlbumMenuItem
    __typename
  }
  contributingArtists {
    ...ViewPrimaryArtistMenuItem
    __typename
  }
  playParams {
    id
    selections
    __typename
  }
  parentalSettings {
    hasExplicitLanguage
    __typename
  }
  ...AddTrackToPlaylistMenuItem
  ...AddTrackToEndOfQueueMenuItem
  ...ShareTrackMenuItem
  ...ReportTrackMenuItem
  ...PlayTrackAsStationMenuItem
  ...DownloadTrackMenuItem
}

fragment AddTrackToPlaylistMenuItem on Track {
  __typename
  id
  uri
  title
}

fragment ViewAlbumMenuItem on Album {
  __typename
  id
  uri
  title
  ...AlbumLink
}

fragment ViewPrimaryArtistMenuItem on ArtistConnection {
  ...PrimaryArtistConnectionLink
  edges {
    node {
      __typename
      id
      uri
      name
    }
    role
    __typename
  }
  __typename
}

fragment PrimaryArtistConnectionLink on ArtistConnection {
  edges {
    node {
      ...ArtistLink
      __typename
    }
    role
    __typename
  }
  __typename
}

fragment ReportTrackMenuItem on Track {
  __typename
  id
  title
  ...reportTrack
}

fragment reportTrack on Track {
  __typename
  id
  uri
}

fragment PlayTrackAsStationMenuItem on Track {
  __typename
  id
  mediaType
  ...playTrack
}

fragment AddTrackToEndOfQueueMenuItem on Track {
  __typename
  id
  title
  ...addTrackToEndOfQueue
}

fragment addTrackToEndOfQueue on Track {
  __typename
  id
  uri
  playParams {
    id
    selections
    __typename
  }
  ...playTrack
  ...classifyTrackEligibility
  ...activateTrackPlaybackFallback
}

fragment ShareTrackMenuItem on Track {
  __typename
  id
  title
  url
  ...shareTrack
}

fragment shareTrack on Track {
  __typename
  id
  uri
  url
  images {
    ...SquareImage
    __typename
  }
  title
  contributingArtists {
    ...getConcatenatedArtistsName
    __typename
  }
}

fragment SquareImage on Image {
  url
  width
  height
  imageType
  __typename
}

fragment DownloadTrackMenuItem on Track {
  __typename
  id
  title
  purchaseContext {
    isPurchased
    __typename
  }
  ...downloadTrack
}

fragment downloadTrack on Track {
  __typename
  id
  uri
  purchaseContext {
    id
    __typename
  }
}

fragment UsePaginationQueryPageInfo on PageInfo {
  hasNextPage
  endCursor
  token
  hasPreviousPage
  startCursor
  __typename
}"""

    /** Changes a playlist's title (and description, visibility). Variables: input (id, updates). The player's text of December 2026. */
    const val UPDATE_DETAILS_HASH = "0564dd76cdcb12ec9193a94e141832374f323953b4aadcb4926c624becbdb911"
    val UPDATE_DETAILS: String = """mutation updatePlaylistDetails(${'$'}input: BatchUpdatePlaylistInput!) {
  batchUpdatePlaylist(input: ${'$'}input) {
    playlist {
      id
      __typename
      title
      visibility
      description
    }
    __typename
  }
}"""
}
