package org.jellyfin.androidtv.ui.browsing;

import static org.koin.java.KoinJavaComponent.inject;

import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.Handler;
import android.util.DisplayMetrics;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.PopupWindow;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.leanback.widget.BaseGridView;
import androidx.leanback.widget.FocusHighlight;
import androidx.leanback.widget.OnItemViewClickedListener;
import androidx.leanback.widget.OnItemViewSelectedListener;
import androidx.leanback.widget.Presenter;
import androidx.leanback.widget.Row;
import androidx.leanback.widget.RowPresenter;
import androidx.leanback.widget.VerticalGridPresenter;
import androidx.lifecycle.Lifecycle;

import org.jellyfin.androidtv.R;
import org.jellyfin.androidtv.constant.ChangeTriggerType;
import org.jellyfin.androidtv.constant.CustomMessage;
import org.jellyfin.androidtv.constant.Extras;
import org.jellyfin.androidtv.constant.GridDirection;
import org.jellyfin.androidtv.constant.ImageType;
import org.jellyfin.androidtv.constant.PosterSize;
import org.jellyfin.androidtv.constant.QueryType;
import org.jellyfin.androidtv.data.model.FilterOptions;
import org.jellyfin.androidtv.data.querying.GetUserViewsRequest;
import org.jellyfin.androidtv.data.repository.CustomMessageRepository;
import org.jellyfin.androidtv.data.service.BackgroundService;
import org.jellyfin.androidtv.databinding.HorizontalGridBrowseBinding;
import org.jellyfin.androidtv.databinding.PopupEmptyBinding;
import org.jellyfin.androidtv.preference.LibraryPreferences;
import org.jellyfin.androidtv.preference.UserPreferences;
import org.jellyfin.androidtv.ui.home.HomeBackdrop;
import org.jellyfin.androidtv.preference.PreferencesRepository;
import org.jellyfin.androidtv.ui.AlphaPickerView;
import org.jellyfin.androidtv.ui.itemhandling.BaseRowItem;
import org.jellyfin.androidtv.ui.itemhandling.ItemLauncher;
import org.jellyfin.androidtv.ui.itemhandling.ItemRowAdapter;
import org.jellyfin.androidtv.ui.itemhandling.ItemRowAdapterHelperKt;
import org.jellyfin.androidtv.ui.presentation.CardPresenter;
import org.jellyfin.androidtv.ui.presentation.HorizontalGridPresenter;
import org.jellyfin.androidtv.util.CoroutineUtils;
import org.jellyfin.androidtv.util.ImageHelper;
import org.jellyfin.androidtv.util.InfoLayoutHelper;
import org.jellyfin.androidtv.util.KeyProcessor;
import org.jellyfin.androidtv.util.UiScale;
import org.jellyfin.androidtv.util.Utils;
import org.jellyfin.androidtv.util.perf.FrameRecorder;
import org.jellyfin.androidtv.util.apiclient.EmptyResponse;
import org.jellyfin.sdk.api.client.ApiClient;
import org.jellyfin.sdk.model.api.BaseItemDto;
import org.jellyfin.sdk.model.api.BaseItemKind;
import org.jellyfin.sdk.model.api.CollectionType;
import org.jellyfin.sdk.model.api.ItemSortBy;
import org.jellyfin.sdk.model.api.SortOrder;

import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import kotlin.Lazy;
import kotlinx.coroutines.flow.MutableStateFlow;
import kotlinx.serialization.json.Json;
import timber.log.Timber;

public class BrowseGridFragment extends Fragment implements View.OnKeyListener {
    private final static int CHUNK_SIZE_MINIMUM = 25;

    private String mainTitle;
    private FragmentActivity mActivity;
    private BaseRowItem mCurrentItem;
    private CompositeClickedListener mClickedListener = new CompositeClickedListener();
    private CompositeSelectedListener mSelectedListener = new CompositeSelectedListener();
    private final Handler mHandler = new Handler();
    private int mCardHeight;
    private BrowseRowDef mRowDef;
    private CardPresenter mCardPresenter;

    private boolean justLoaded = true;
    private PosterSize mPosterSizeSetting = PosterSize.MED;
    private int mPosterScale = 100;
    private ImageType mImageType = ImageType.POSTER;
    private GridDirection mGridDirection = GridDirection.HORIZONTAL;
    private boolean determiningPosterSize = false;

    private UUID mParentId;
    private BaseItemDto mFolder;
    private LibraryPreferences libraryPreferences;

    private HorizontalGridBrowseBinding binding;
    private ItemRowAdapter mAdapter;
    private Presenter mGridPresenter;
    private Presenter.ViewHolder mGridViewHolder;
    private BaseGridView mGridView;
    private int mSelectedPosition = -1;
    private int mGridHeight = -1;
    private int mGridWidth = -1;
    private int mGridWidthPx = -1;
    private int mGridItemSpacingHorizontal = 0;
    private int mGridItemSpacingVertical = 0;
    private int mGridPaddingLeft = 0;
    private int mGridPaddingRight = 0;
    private int mGridPaddingTop = 0;

    private final Lazy<BackgroundService> backgroundService = inject(BackgroundService.class);
    private final Lazy<PreferencesRepository> preferencesRepository = inject(PreferencesRepository.class);
    private final Lazy<CustomMessageRepository> customMessageRepository = inject(CustomMessageRepository.class);
    private final Lazy<ItemLauncher> itemLauncher = inject(ItemLauncher.class);
    private final Lazy<KeyProcessor> keyProcessor = inject(KeyProcessor.class);
    private final Lazy<ApiClient> api = inject(ApiClient.class);
    private final Lazy<UserPreferences> userPreferences = inject(UserPreferences.class);

    private int mCardsScreenEst = 0;
    private int mCardsScreenStride = 0;
    private double mCardFocusScale = 1.15; // 115%, just a default we use the resource card_scale_focus otherwise
    private final int MIN_NUM_CARDS = 5; // minimum number of visible cards we allow, this results in more empty space
    // Room left and right of the cards, about where the title above starts
    private static final int GRID_SIDE_MARGIN_DP = 48;
    private static final int LETTER_RAIL_SPACE_DP = 40; // letter bar (24dp) with its margin at the right edge, as in updateLetterRail
    private final int VIEW_SELECT_UPDATE_DELAY = 250; // delay in ms until we update the top-row info for a selected item

    private boolean mDirty = true; // CardHeight, RowDef or GridSize changed

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // init with some working defaults
        DisplayMetrics display = requireContext().getResources().getDisplayMetrics();
        // top + bottom in dp, elements scale with density so adjust accordingly
        // 16 dp more than before: room between the filter chips and the covers
        mGridHeight = Math.round(display.heightPixels / getResources().getDisplayMetrics().density - 146.6f);
        mGridWidth = Math.round(display.widthPixels / getResources().getDisplayMetrics().density);
        mGridWidthPx = display.widthPixels;

        mActivity = getActivity();

        mFolder = Json.Default.decodeFromString(BaseItemDto.Companion.serializer(), getArguments().getString(Extras.Folder));
        mParentId = mFolder.getId();
        mainTitle = mFolder.getName();
        libraryPreferences = preferencesRepository.getValue().getLibraryPreferences(Objects.requireNonNull(mFolder.getDisplayPreferencesId()));
        mPosterSizeSetting = libraryPreferences.get(LibraryPreferences.Companion.getPosterSize());
        mPosterScale = posterScale();
        mImageType = libraryPreferences.get(LibraryPreferences.Companion.getImageType());
        mGridDirection = libraryPreferences.get(LibraryPreferences.Companion.getGridDirection());
        mCardFocusScale = getResources().getFraction(R.fraction.card_scale_focus, 1, 1);

        if (mGridDirection.equals(GridDirection.VERTICAL))
            setGridPresenter(new VerticalGridPresenter(FocusHighlight.ZOOM_FACTOR_LARGE, false));
        else
            setGridPresenter(new HorizontalGridPresenter());

        sortOptions = new HashMap<>();
        {
            boolean isTvShows = mFolder.getCollectionType() == CollectionType.TVSHOWS;

            sortOptions.put(0, new SortOption(getString(R.string.lbl_name), ItemSortBy.SORT_NAME, SortOrder.ASCENDING));
            if (isTvShows) {
                sortOptions.put(1, new SortOption(getString(R.string.lbl_date_show_added), ItemSortBy.DATE_CREATED, SortOrder.DESCENDING));
            } else {
                sortOptions.put(1, new SortOption(getString(R.string.lbl_date_added), ItemSortBy.DATE_CREATED, SortOrder.DESCENDING));
            }
            sortOptions.put(2, new SortOption(getString(R.string.lbl_premier_date), ItemSortBy.PREMIERE_DATE, SortOrder.DESCENDING));
            sortOptions.put(3, new SortOption(getString(R.string.lbl_rating), ItemSortBy.OFFICIAL_RATING, SortOrder.ASCENDING));
            sortOptions.put(4, new SortOption(getString(R.string.lbl_community_rating), ItemSortBy.COMMUNITY_RATING, SortOrder.DESCENDING));
            sortOptions.put(5, new SortOption(getString(R.string.lbl_critic_rating), ItemSortBy.CRITIC_RATING, SortOrder.DESCENDING));

            if (isTvShows) {
                sortOptions.put(6, new SortOption(getString(R.string.lbl_last_played), ItemSortBy.SERIES_DATE_PLAYED, SortOrder.DESCENDING));
                sortOptions.put(7, new SortOption(getString(R.string.lbl_date_episode_added), ItemSortBy.DATE_LAST_CONTENT_ADDED, SortOrder.DESCENDING));
            } else {
                sortOptions.put(6, new SortOption(getString(R.string.lbl_last_played), ItemSortBy.DATE_PLAYED, SortOrder.DESCENDING));
                if (mFolder.getCollectionType() == CollectionType.MOVIES) {
                    sortOptions.put(7, new SortOption(getString(R.string.lbl_runtime), ItemSortBy.RUNTIME, SortOrder.ASCENDING));
                }
            }
        }

        setDefaultGridRowCols(mPosterSizeSetting, mImageType);
        setAutoCardGridValues();
        setupQueries();
        setupEventListeners();
    }

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = HorizontalGridBrowseBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        createGrid();
        loadGrid();
        addTools();
    }

    @Override
    public boolean onKey(View v, int keyCode, KeyEvent event) {
        if (event.getAction() != KeyEvent.ACTION_UP) return false;
        return keyProcessor.getValue().handleKey(keyCode, mCurrentItem, mActivity);
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();

        binding = null;
        mGridView = null;
    }

    private void createGrid() {
        mGridViewHolder = mGridPresenter.onCreateViewHolder(binding.rowsFragment);
        if (mGridViewHolder instanceof HorizontalGridPresenter.ViewHolder) {
            mGridView = ((HorizontalGridPresenter.ViewHolder) mGridViewHolder).getGridView();
            mGridView.setGravity(Gravity.CENTER_VERTICAL);
            // Down in the bottom row stays there instead of jumping into the letter rail at the right; up still reaches the chips
            mGridView.setOnKeyInterceptListener(event -> {
                if (event.getKeyCode() != KeyEvent.KEYCODE_DPAD_DOWN || !(mGridPresenter instanceof HorizontalGridPresenter)) return false;
                int rows = ((HorizontalGridPresenter) mGridPresenter).getNumberOfRows();
                int position = mGridView.getSelectedPosition();
                boolean lastRow = position >= 0 && (position % rows == rows - 1 || position == mGridView.getAdapter().getItemCount() - 1);
                return lastRow;
            });
            ViewGroup.MarginLayoutParams titleMargin = (ViewGroup.MarginLayoutParams) binding.title.getLayoutParams();
            ViewGroup.MarginLayoutParams clockMargin = (ViewGroup.MarginLayoutParams) binding.clock.getLayoutParams();
            mGridView.setPadding(titleMargin.getMarginStart(), mGridPaddingTop, clockMargin.getMarginEnd(), mGridPaddingTop); // prevent initial card cutoffs
        } else if (mGridViewHolder instanceof VerticalGridPresenter.ViewHolder) {
            mGridView = ((VerticalGridPresenter.ViewHolder) mGridViewHolder).getGridView();
            mGridView.setGravity(Gravity.CENTER_HORIZONTAL);
            mGridView.setPadding(mGridPaddingLeft, mGridPaddingTop, mGridPaddingRight, mGridPaddingTop); // prevent initial card cutoffs
        }
        // A focused card is drawn larger than its slot: never cut it off at the edge of the grid
        mGridView.setClipToPadding(false);
        mGridView.setClipChildren(false);
        binding.rowsFragment.setClipChildren(false);
        binding.rowsFragment.setClipToPadding(false);
        mGridView.setHorizontalSpacing(mGridItemSpacingHorizontal);
        mGridView.setVerticalSpacing(mGridItemSpacingVertical);
        int cellsPerLine = mGridPresenter instanceof VerticalGridPresenter
                ? ((VerticalGridPresenter) mGridPresenter).getNumberOfColumns()
                : ((HorizontalGridPresenter) mGridPresenter).getNumberOfRows();
        mCellsPerLine = cellsPerLine;
        BrowseGridFragmentHelperKt.tuneRecycling(mGridView, cellsPerLine);
        mGridView.setFocusable(true);
        mGridView.setOnUnhandledKeyListener(event -> BrowseGridFragmentHelperKt.moveGridFocus(mGridView, event));
        binding.rowsFragment.removeAllViews();
        binding.rowsFragment.addView(mGridViewHolder.view);

        updateAdapter();

        // Focus the grid by default
        mGridView.requestFocus();
    }

    private void updateAdapter() {
        if (mGridView != null) {
            mGridPresenter.onBindViewHolder(mGridViewHolder, mAdapter);
            if (mSelectedPosition != -1) {
                mGridView.setSelectedPosition(mSelectedPosition);
            }
        }
    }

    /**
     * Sets the grid presenter.
     */
    public void setGridPresenter(HorizontalGridPresenter gridPresenter) {
        if (gridPresenter == null) {
            throw new IllegalArgumentException("Grid presenter may not be null");
        }
        gridPresenter.setOnItemViewSelectedListener(mRowSelectedListener);
        gridPresenter.setOnItemViewClickedListener(mClickedListener);
        gridPresenter.setShadowEnabled(false);
        // The card clips its own rounded corners, a second rounded clip around every card costs a lot of GPU time
        gridPresenter.enableChildRoundedCorners(false);
        mGridPresenter = gridPresenter;
    }

    /**
     * Sets the grid presenter.
     */
    public void setGridPresenter(VerticalGridPresenter gridPresenter) {
        if (gridPresenter == null) {
            throw new IllegalArgumentException("Grid presenter may not be null");
        }
        gridPresenter.setOnItemViewSelectedListener(mRowSelectedListener);
        gridPresenter.setOnItemViewClickedListener(mClickedListener);
        gridPresenter.setShadowEnabled(false);
        // The card clips its own rounded corners, a second rounded clip around every card costs a lot of GPU time
        gridPresenter.enableChildRoundedCorners(false);
        mGridPresenter = gridPresenter;
    }

    public void setItem(BaseRowItem item) {
        if (item != null) {
            binding.title.setText(item.getFullName(requireContext()));
            InfoLayoutHelper.addInfoRow(requireContext(), item.getBaseItem(), binding.infoRow, true);
        } else {
            binding.title.setText("");
            binding.infoRow.removeAllViews();
        }
    }

    public class SortOption {
        public String name;
        public ItemSortBy value;
        public SortOrder order;

        public SortOption(String name, ItemSortBy value, SortOrder order) {
            this.name = name;
            this.value = value;
            this.order = order;
        }
    }

    private Map<Integer, SortOption> sortOptions;

    private SortOption getSortOption(ItemSortBy value) {
        for (SortOption sortOption : sortOptions.values()) {
            if (sortOption.value.equals(value)) return sortOption;
        }

        return new SortOption(getString(R.string.lbl_bracket_unknown), ItemSortBy.SORT_NAME, SortOrder.ASCENDING);
    }

    public void setStatusText(String folderName) {
        String text = getString(R.string.lbl_showing) + " ";
        FilterOptions filters = mAdapter.getFilters();
        if (filters == null || (!filters.isFavoriteOnly() && !filters.isUnwatchedOnly() && filters.getGenre() == null)) {
            text += getString(R.string.lbl_all_items);
        } else {
            List<String> parts = new ArrayList<>();
            if (filters.isUnwatchedOnly()) parts.add(getString(R.string.lbl_unwatched));
            if (filters.isFavoriteOnly()) parts.add(getString(R.string.lbl_favorites));
            if (parts.isEmpty()) parts.add(getString(R.string.lbl_all_items));
            if (filters.getGenre() != null) parts.add(getString(R.string.genre_filter_status, filters.getGenre()));
            text += TextUtils.join(" ", parts);
        }

        if (mAdapter.getStartLetter() != null) {
            text += " " + getString(R.string.lbl_starting_with) + " " + mAdapter.getStartLetter();
        }

        text += " " + getString(R.string.lbl_from) + " '" + folderName + "' " + getString(R.string.lbl_sorted_by) + " " + getSortOption(mAdapter.getSortBy()).name;

        binding.statusText.setText(text);
    }

    final private OnItemViewSelectedListener mRowSelectedListener =
            new OnItemViewSelectedListener() {
                @Override
                public void onItemSelected(Presenter.ViewHolder itemViewHolder, Object item,
                                           RowPresenter.ViewHolder rowViewHolder, Row row) {
                    FrameRecorder.INSTANCE.markStep();
                    int position = mGridView.getSelectedPosition();
                    Timber.d("row selected position %s", position);
                    if (position != mSelectedPosition) {
                        mSelectedPosition = position;
                    }
                    // Update the counter
                    updateCounter(position + 1);
                    prefetchAhead(position);
                    if (position >= 0) {
                        mSelectedListener.onItemSelected(itemViewHolder, item, rowViewHolder, row);
                    }
                }
            };

    // Lines of cards ahead of the selection whose images are loaded into the disk cache in advance
    private static final int PREFETCH_LINES = 3;
    private int mCellsPerLine = 1;
    // Highest adapter position already prefetched, reset whenever the items are loaded again
    private int mPrefetchedUpTo = -1;

    private void prefetchAhead(int position) {
        if (mAdapter == null || mCardPresenter == null || position < 0) return;

        int end = Math.min(mAdapter.size(), position + 1 + PREFETCH_LINES * mCellsPerLine);
        java.util.List<Object> items = new java.util.ArrayList<>();
        for (int i = Math.max(position + 1, mPrefetchedUpTo + 1); i < end; i++) {
            Object item = mAdapter.get(i);
            // Not loaded yet: stop here and try again on the next move
            if (!(item instanceof BaseRowItem)) break;
            items.add(item);
            mPrefetchedUpTo = i;
        }

        if (!items.isEmpty()) mCardPresenter.prefetchImages(requireContext(), items);
    }

    private void retrieveItems() {
        mPrefetchedUpTo = -1;
        mAdapter.Retrieve();
    }

    public void updateCounter(int position) {
        if (mAdapter != null) {
            binding.counter.setText(MessageFormat.format("{0} | {1}", position, mAdapter.getTotalItems()));
        }
    }

    private void setRowDef(final BrowseRowDef rowDef) {
        if (mRowDef == null || mRowDef.hashCode() != rowDef.hashCode()) {
            mDirty = true;
        }
        mRowDef = rowDef;
    }

    private double getCardWidthBy(final double cardHeight, ImageType imageType, BaseItemDto folder) {
        switch (imageType) {
            case POSTER:
                // special handling for square posters
                BaseItemKind fType = folder.getType();
                if (fType == BaseItemKind.AUDIO || fType == BaseItemKind.GENRE || fType == BaseItemKind.MUSIC_ALBUM || fType == BaseItemKind.MUSIC_ARTIST || fType == BaseItemKind.MUSIC_GENRE) {
                    return cardHeight;
                } else if (fType == BaseItemKind.COLLECTION_FOLDER && CollectionType.MUSIC.equals(folder.getCollectionType())) {
                    return cardHeight;
                } else {
                    return cardHeight * ImageHelper.ASPECT_RATIO_2_3;
                }
            case THUMB:
                return cardHeight * ImageHelper.ASPECT_RATIO_16_9;
            case BANNER:
                return cardHeight * ImageHelper.ASPECT_RATIO_BANNER;
            default:
                throw new IllegalStateException("Unexpected value: " + imageType);
        }
    }

    private double getCardHeightBy(final double cardWidth, ImageType imageType, BaseItemDto folder) {
        switch (imageType) {
            case POSTER:
                // special handling for square posters
                BaseItemKind fType = folder.getType();
                if (fType == BaseItemKind.AUDIO || fType == BaseItemKind.GENRE || fType == BaseItemKind.MUSIC_ALBUM || fType == BaseItemKind.MUSIC_ARTIST || fType == BaseItemKind.MUSIC_GENRE) {
                    return cardWidth;
                } else if (fType == BaseItemKind.COLLECTION_FOLDER && CollectionType.MUSIC.equals(folder.getCollectionType())) {
                    return cardWidth;
                } else {
                    return cardWidth / ImageHelper.ASPECT_RATIO_2_3;
                }
            case THUMB:
                return cardWidth / ImageHelper.ASPECT_RATIO_16_9;
            case BANNER:
                return cardWidth / ImageHelper.ASPECT_RATIO_BANNER;
            default:
                throw new IllegalArgumentException("Unexpected value: " + imageType);
        }
    }

    private void setDefaultGridRowCols(PosterSize posterSize, ImageType imageType) {
        // HINT: use uneven Rows/Cols if possible, so selected middle lines up with TV middle!
        if (mGridPresenter instanceof VerticalGridPresenter) {
            int numCols;
            switch (posterSize) {
                case SMALLEST:
                    numCols = imageType.equals(ImageType.BANNER) ? 6 : imageType.equals(ImageType.THUMB) ? 11 : 15;
                    break;
                case SMALL:
                    numCols = imageType.equals(ImageType.BANNER) ? 5 : imageType.equals(ImageType.THUMB) ? 9 : 13;
                    break;
                case MED:
                    numCols = imageType.equals(ImageType.BANNER) ? 4 : imageType.equals(ImageType.THUMB) ? 7 : 11;
                    break;
                case LARGE:
                    numCols = imageType.equals(ImageType.BANNER) ? 3 : imageType.equals(ImageType.THUMB) ? 5 : 7;
                    break;
                case X_LARGE:
                    numCols = imageType.equals(ImageType.BANNER) ? 2 : imageType.equals(ImageType.THUMB) ? 3 : 5;
                    break;
                default:
                    throw new IllegalStateException("Unexpected value: " + mPosterSizeSetting);
            }
            // The counts are chosen for 100 %, a larger interface shows fewer and larger cards
            ((VerticalGridPresenter) mGridPresenter).setNumberOfColumns(UiScale.scaleCount(requireContext(), numCols));
        } else if (mGridPresenter instanceof HorizontalGridPresenter) {
            int numRows;
            switch (posterSize) {
                case SMALLEST:
                    numRows = imageType.equals(ImageType.BANNER) ? 13 : imageType.equals(ImageType.THUMB) ? 7 : 5;
                    break;
                case SMALL:
                    numRows = imageType.equals(ImageType.BANNER) ? 11 : imageType.equals(ImageType.THUMB) ? 6 : 4;
                    break;
                case MED:
                    numRows = imageType.equals(ImageType.BANNER) ? 9 : imageType.equals(ImageType.THUMB) ? 5 : 3;
                    break;
                case LARGE:
                    numRows = imageType.equals(ImageType.BANNER) ? 7 : imageType.equals(ImageType.THUMB) ? 4 : 2;
                    break;
                case X_LARGE:
                    numRows = imageType.equals(ImageType.BANNER) ? 5 : imageType.equals(ImageType.THUMB) ? 2 : 1;
                    break;
                default:
                    throw new IllegalStateException("Unexpected value: " + mPosterSizeSetting);
            }
            ((HorizontalGridPresenter) mGridPresenter).setNumberOfRows(UiScale.scaleCount(requireContext(), numRows));
        }
    }

    private int posterScale() {
        Integer scale = libraryPreferences.get(LibraryPreferences.Companion.getPosterScale());
        return Math.max(50, Math.min(200, scale));
    }

    private void setAutoCardGridValues() {
        if (mGridPresenter == null) {
            Timber.e("Invalid presenter, cant calculate CardGridValues!");
            return;
        }
        // All sizes here are in dp, the grid view gets pixels at the end
        double cardScaling = Math.max(mCardFocusScale - 1.0, 0.0);
        int gap = Math.max(userPreferences.getValue().get(UserPreferences.Companion.getCoverSpacing()), 0);
        int cardHeightInt;
        int paddingLeftInt;
        int paddingRightInt;
        int paddingTopInt;
        int paddingLeftPx = -1; // set when the side padding is already worked out in pixels
        int paddingRightPx = -1;
        int numRows = 0;
        int numCols = 0;

        // With a fine adjustment the cards get exactly that size: as many rows or columns as fit, the rest is
        // shared out as margin. Without one the step's count fills the screen as before.
        double scale = mPosterScale / 100.0;
        boolean customSize = mPosterScale != 100;
        double fixedCardHeight = -1;
        double fixedCardWidth = -1;

        if (mGridPresenter instanceof HorizontalGridPresenter) {
            numRows = ((HorizontalGridPresenter) mGridPresenter).getNumberOfRows();
            if (customSize) {
                double baseHeight = (mGridHeight - (numRows - 1) * gap) / (numRows + cardScaling);
                double height = baseHeight * scale;
                numRows = Math.max((int) Math.floor((mGridHeight + gap - height * cardScaling) / (height + gap)), 1);
                fixedCardHeight = Math.min(height, (mGridHeight - (numRows - 1) * gap) / (numRows + cardScaling));
                ((HorizontalGridPresenter) mGridPresenter).setNumberOfRows(numRows);
            } else if (numRows == 1) { // reduce size so minimal cards are shown
                numRows = 0;
                numCols = MIN_NUM_CARDS;
            }
        } else if (mGridPresenter instanceof VerticalGridPresenter) {
            numCols = ((VerticalGridPresenter) mGridPresenter).getNumberOfColumns();
            if (customSize) {
                double width = mGridWidth - LETTER_RAIL_SPACE_DP - 2 * GRID_SIDE_MARGIN_DP;
                double baseWidth = (width - (numCols - 1) * gap) / (numCols + cardScaling);
                double cardWidth = baseWidth * scale;
                numCols = Math.max((int) Math.floor((width + gap - cardWidth * cardScaling) / (cardWidth + gap)), 1);
                fixedCardWidth = Math.min(cardWidth, (width - (numCols - 1) * gap) / (numCols + cardScaling));
                ((VerticalGridPresenter) mGridPresenter).setNumberOfColumns(numCols);
            }
        }

        if (numRows > 0) {
            // Half of the growth of a focused card stays free above the first and below the last row
            double cardHeight = fixedCardHeight > 0 ? fixedCardHeight : (mGridHeight - (numRows - 1) * gap) / (numRows + cardScaling);
            cardHeightInt = (int) Math.floor(cardHeight);
            paddingTopInt = Math.max((mGridHeight - (cardHeightInt * numRows + gap * (numRows - 1))) / 2, 0);
            int cardWidthInt = (int) getCardWidthBy(cardHeightInt, mImageType, mFolder);
            // Same side margin as the vertical grid, so both look alike and line up with the title above
            paddingLeftInt = Math.max(GRID_SIDE_MARGIN_DP, (int) Math.round((cardWidthInt * cardScaling) / 2.0));
            paddingRightInt = paddingLeftInt;
            int cardsCol = (int) Math.round(((double) mGridWidth / (cardWidthInt + gap)) + 0.5);
            mCardsScreenEst = numRows * cardsCol;
            mCardsScreenStride = numRows;
        } else {
            numCols = Math.max(numCols, 1);
            // The letter bar sits at the right edge, the cards must end before it, whether it shows or not
            int railWidth = mGridPresenter instanceof VerticalGridPresenter ? LETTER_RAIL_SPACE_DP : 0;
            int width = mGridWidth - railWidth - 2 * GRID_SIDE_MARGIN_DP;
            double cardWidth = fixedCardWidth > 0 ? fixedCardWidth : (width - (numCols - 1) * gap) / (numCols + cardScaling);
            cardHeightInt = (int) Math.floor(getCardHeightBy(cardWidth, mImageType, mFolder));
            // Side padding in pixels: rounding every card up to whole pixels must not make the row wider than the screen,
            // the grid would then scroll sideways when the last column gets the focus
            double density = getResources().getDisplayMetrics().density;
            int cardPx = (int) Math.ceil(getCardWidthBy(cardHeightInt, mImageType, mFolder) * density) + 1;
            int gapPx = Utils.convertDpToPixel(requireContext(), gap);
            int railPx = Utils.convertDpToPixel(requireContext(), railWidth);
            int freePx = Math.max(mGridWidthPx - railPx - (cardPx * numCols + gapPx * (numCols - 1)), 0);
            // freePx includes both side margins, it is split evenly below
            // The grid itself ends before the letter bar (see updateLetterRail), so the padding is the same on both sides
            paddingLeftPx = freePx / 2;
            paddingRightPx = freePx - paddingLeftPx;
            paddingLeftInt = 0;
            paddingRightInt = 0;
            // The focused card grows around its whole height (poster plus title), so give the first row a little more room on top
            paddingTopInt = (int) Math.round((cardHeightInt * cardScaling) / 2.0) + 12;
            int cardsRow = (int) Math.round(((double) mGridHeight / (cardHeightInt + gap)) + 0.5);
            mCardsScreenEst = numCols * cardsRow;
            mCardsScreenStride = numCols;
        }

        if (mCardHeight != cardHeightInt) {
            mDirty = true;
        }
        mCardHeight = cardHeightInt;
        mGridItemSpacingHorizontal = Utils.convertDpToPixel(requireContext(), gap);
        mGridItemSpacingVertical = Utils.convertDpToPixel(requireContext(), gap);
        mGridPaddingLeft = paddingLeftPx >= 0 ? paddingLeftPx : Utils.convertDpToPixel(requireContext(), paddingLeftInt);
        mGridPaddingRight = paddingRightPx >= 0 ? paddingRightPx : Utils.convertDpToPixel(requireContext(), paddingRightInt);
        mGridPaddingTop = Utils.convertDpToPixel(requireContext(), paddingTopInt);
    }

    private void setupQueries() {
        if (mFolder.getType() == BaseItemKind.USER_VIEW || mFolder.getType() == BaseItemKind.COLLECTION_FOLDER) {
            CollectionType type = mFolder.getCollectionType() != null ? mFolder.getCollectionType() : CollectionType.UNKNOWN;
            if (type == CollectionType.MUSIC) {
                //Special queries needed for album artists
                String includeType = getArguments().getString(Extras.IncludeType, null);
                if ("AlbumArtist".equals(includeType)) {
                    setRowDef(new BrowseRowDef("", BrowsingUtils.createAlbumArtistsRequest(mParentId), CHUNK_SIZE_MINIMUM, new ChangeTriggerType[]{}));
                    return;
                } else if ("Artist".equals(includeType)) {
                    setRowDef(new BrowseRowDef("", BrowsingUtils.createArtistsRequest(mParentId), CHUNK_SIZE_MINIMUM, new ChangeTriggerType[]{}));
                    return;
                }
            }
        }

        setRowDef(new BrowseRowDef("", BrowsingUtils.createBrowseGridItemsRequest(mFolder), CHUNK_SIZE_MINIMUM, false, true));
    }

    @Override
    public void onResume() {
        super.onResume();

        PosterSize posterSizeSetting = libraryPreferences.get(LibraryPreferences.Companion.getPosterSize());
        int posterScale = posterScale();
        ImageType imageType = libraryPreferences.get(LibraryPreferences.Companion.getImageType());
        GridDirection gridDirection = libraryPreferences.get(LibraryPreferences.Companion.getGridDirection());

        if (mImageType != imageType || mPosterSizeSetting != posterSizeSetting || mPosterScale != posterScale || mGridDirection != gridDirection || mDirty) {
            determiningPosterSize = true;

            mImageType = imageType;
            mPosterSizeSetting = posterSizeSetting;
            mPosterScale = posterScale;
            mGridDirection = gridDirection;

            if (mGridDirection.equals(GridDirection.VERTICAL) && (mGridPresenter == null || !(mGridPresenter instanceof VerticalGridPresenter))) {
                setGridPresenter(new VerticalGridPresenter(FocusHighlight.ZOOM_FACTOR_LARGE, false));
            } else if (mGridDirection.equals(GridDirection.HORIZONTAL) && (mGridPresenter == null || !(mGridPresenter instanceof HorizontalGridPresenter))) {
                setGridPresenter(new HorizontalGridPresenter());
            }
            setDefaultGridRowCols(mPosterSizeSetting, mImageType);
            setAutoCardGridValues();
            createGrid();
            loadGrid();
            determiningPosterSize = false;
        }

        if (!justLoaded) {
            //Re-retrieve anything that needs it but delay slightly so we don't take away gui landing
            if (mAdapter != null) {
                mHandler.postDelayed(() -> {
                    if (!getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.STARTED))
                        return;

                    if (mAdapter != null && mAdapter.size() > 0) {
                        if (mAdapter.ReRetrieveIfNeeded()) {
                            // Reloaded items may differ from the prefetched ones
                            mPrefetchedUpTo = -1;
                        } else {
                            refreshCurrentItem();
                        }
                    }
                }, 500);
            }
        } else {
            justLoaded = false;
        }
    }

    private void buildAdapter() {
        mCardPresenter = new CardPresenter(false, mImageType, mCardHeight, true);

        Timber.d("buildAdapter cardHeight <%s> getCardWidthBy <%s> chunks <%s> type <%s>", mCardHeight, (int) getCardWidthBy(mCardHeight, mImageType, mFolder), mRowDef.getChunkSize(), mRowDef.getQueryType().toString());

        // adapt chunk size if needed
        int chunkSize = mRowDef.getChunkSize();
        if (mCardsScreenEst > 0 && mCardsScreenEst >= chunkSize) {
            chunkSize = Math.min(mCardsScreenEst + mCardsScreenStride, 150); // cap at 150
            Timber.d("buildAdapter adjusting chunkSize to <%s> screenEst <%s>", chunkSize, mCardsScreenEst);
        }
        chunkSize=100;

        switch (mRowDef.getQueryType()) {
            case NextUp:
                mAdapter = new ItemRowAdapter(requireContext(), mRowDef.getNextUpQuery(), true, mCardPresenter, null);
                break;
            case Views:
                mAdapter = new ItemRowAdapter(requireContext(), GetUserViewsRequest.INSTANCE, mCardPresenter, null);
                break;
            case SimilarSeries:
                mAdapter = new ItemRowAdapter(requireContext(), mRowDef.getSimilarQuery(), QueryType.SimilarSeries, mCardPresenter, null);
                break;
            case SimilarMovies:
                mAdapter = new ItemRowAdapter(requireContext(), mRowDef.getSimilarQuery(), QueryType.SimilarMovies, mCardPresenter, null);
                break;
            case LiveTvChannel:
                mAdapter = new ItemRowAdapter(requireContext(), mRowDef.getTvChannelQuery(), 40, mCardPresenter, null);
                break;
            case LiveTvProgram:
                mAdapter = new ItemRowAdapter(requireContext(), mRowDef.getProgramQuery(), mCardPresenter, null);
                break;
            case LiveTvRecording:
                mAdapter = new ItemRowAdapter(requireContext(), mRowDef.getRecordingQuery(), chunkSize, mCardPresenter, null);
                break;
            case Artists:
                mAdapter = new ItemRowAdapter(requireContext(), mRowDef.getArtistsQuery(), chunkSize, mCardPresenter, null);
                break;
            case AlbumArtists:
                mAdapter = new ItemRowAdapter(requireContext(), mRowDef.getAlbumArtistsQuery(), chunkSize, mCardPresenter, null);
                break;
            default:
                mAdapter = new ItemRowAdapter(requireContext(), mRowDef.getQuery(), chunkSize, mRowDef.getPreferParentThumb(), mRowDef.isStaticHeight(), mCardPresenter, null);
                break;
        }
        mDirty = false;

        FilterOptions filters = new FilterOptions();
        filters.setFavoriteOnly(libraryPreferences.get(LibraryPreferences.Companion.getFilterFavoritesOnly()));
        filters.setUnwatchedOnly(libraryPreferences.get(LibraryPreferences.Companion.getFilterUnwatchedOnly()));

        mAdapter.setRetrieveFinishedListener(new EmptyResponse(getLifecycle()) {
            @Override
            public void onResponse() {
                if (!isActive()) return;
                setStatusText(mFolder.getName());
                if (mCurrentItem == null) { // don't mess-up pos via loadMoreItemsIfNeeded
                    setItem(null);
                    updateCounter(mAdapter.getTotalItems() > 0 ? 1 : 0);
                }
                mLetterButton.setVisibility(ItemSortBy.SORT_NAME.equals(mAdapter.getSortBy()) ? View.VISIBLE : View.GONE);
                updateLetterRail();
                if (mAdapter.getItemsLoaded() == 0) {
                    binding.toolBar.requestFocus();
                    mGridView.setFocusable(false);
                    mHandler.postDelayed(() -> {
                        if (!getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.STARTED))
                            return;

                        binding.title.setText(mFolder.getName());
                    }, 500);
                } else if (mGridView != null) {
                    mGridView.setFocusable(true);
                    mGridView.requestFocus();
                }
            }
        });
        mAdapter.setFilters(filters);

        updateAdapter();
    }

    public void loadGrid() {
        if (mCardPresenter == null || mAdapter == null || mDirty) {
            buildAdapter();
        }

        mAdapter.setSortBy(getSortOption(libraryPreferences.get(LibraryPreferences.Companion.getSortBy())));
        retrieveItems();
    }

    private Button mSortButton;
    private ImageButton mSettingsButton;
    private Button mUnwatchedButton;
    private Button mFavoriteButton;
    private Button mGenreButton;
    private Button mLetterButton;

    private void updateDisplayPrefs() {
        CoroutineUtils.runOnLifecycle(getLifecycle(), (coroutineScope, continuation) -> {
            libraryPreferences.set(LibraryPreferences.Companion.getFilterFavoritesOnly(), mAdapter.getFilters().isFavoriteOnly());
            libraryPreferences.set(LibraryPreferences.Companion.getFilterUnwatchedOnly(), mAdapter.getFilters().isUnwatchedOnly());
            libraryPreferences.set(LibraryPreferences.Companion.getSortBy(), mAdapter.getSortBy());
            libraryPreferences.set(LibraryPreferences.Companion.getSortOrder(), getSortOption(mAdapter.getSortBy()).order);
            return libraryPreferences.commit(continuation);
        });
    }

    private void addTools() {
        //Add tools
        int size = Utils.convertDpToPixel(requireContext(), 26);

        mSortButton = createChip(R.drawable.ic_sort, getString(R.string.lbl_sort_by));
        mSortButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                //Create sort menu
                PopupMenu sortMenu = new PopupMenu(getActivity(), binding.toolBar, Gravity.END);
                for (Map.Entry<Integer, SortOption> entry : sortOptions.entrySet()) {
                    MenuItem item = sortMenu.getMenu().add(0, entry.getKey(), entry.getKey(), entry.getValue().name);
                    item.setChecked(entry.getValue().value.equals(libraryPreferences.get(LibraryPreferences.Companion.getSortBy())));
                }
                sortMenu.getMenu().setGroupCheckable(0, true, true);
                sortMenu.setOnMenuItemClickListener(new PopupMenu.OnMenuItemClickListener() {
                    @Override
                    public boolean onMenuItemClick(MenuItem item) {
                        mAdapter.setSortBy(Objects.requireNonNull(sortOptions.get(item.getItemId())));
                        updateSortChip();
                        retrieveItems();
                        item.setChecked(true);
                        updateDisplayPrefs();
                        return true;
                    }
                });
                sortMenu.show();
            }
        });
        mSortButton.setContentDescription(getString(R.string.lbl_sort_by));

        binding.toolBar.addView(mSortButton);
        updateSortChip();

        if (mRowDef.getQueryType() == QueryType.Items) {
            mUnwatchedButton = createChip(R.drawable.ic_unwatch, getString(R.string.lbl_unwatched));
            mUnwatchedButton.setActivated(mAdapter.getFilters().isUnwatchedOnly());
            mUnwatchedButton.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    FilterOptions filters = mAdapter.getFilters();
                    if (filters == null) filters = new FilterOptions();

                    filters.setUnwatchedOnly(!filters.isUnwatchedOnly());
                    mUnwatchedButton.setActivated(filters.isUnwatchedOnly());
                    mAdapter.setFilters(filters);
                    retrieveItems();
                    updateDisplayPrefs();
                }
            });
            mUnwatchedButton.setContentDescription(getString(R.string.lbl_unwatched));
            binding.toolBar.addView(mUnwatchedButton);
        }

        mFavoriteButton = createChip(R.drawable.ic_heart, getString(R.string.lbl_favorites));
        mFavoriteButton.setActivated(mAdapter.getFilters().isFavoriteOnly());
        mFavoriteButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                FilterOptions filters = mAdapter.getFilters();
                if (filters == null) filters = new FilterOptions();

                filters.setFavoriteOnly(!filters.isFavoriteOnly());
                mFavoriteButton.setActivated(filters.isFavoriteOnly());
                mAdapter.setFilters(filters);
                retrieveItems();
                updateDisplayPrefs();
            }
        });
        mFavoriteButton.setContentDescription(getString(R.string.lbl_favorite));
        binding.toolBar.addView(mFavoriteButton);

        mGenreButton = createChip(R.drawable.ic_masks, getString(R.string.lbl_genres));
        updateGenreChip();
        mGenreButton.setOnClickListener(v -> BrowseGridFragmentHelperKt.loadLibraryGenres(this, api.getValue(), mParentId, genres -> {
            if (binding == null) return null;
            if (genres.isEmpty()) {
                Toast.makeText(requireContext(), R.string.genre_filter_none, Toast.LENGTH_SHORT).show();
                return null;
            }
            String current = mAdapter.getFilters() != null ? mAdapter.getFilters().getGenre() : null;
            PopupMenu genreMenu = new PopupMenu(requireContext(), binding.toolBar, Gravity.END);
            MenuItem all = genreMenu.getMenu().add(0, 0, 0, getString(R.string.genre_filter_all));
            all.setChecked(current == null);
            for (int i = 0; i < genres.size(); i++) {
                MenuItem item = genreMenu.getMenu().add(0, i + 1, i + 1, genres.get(i));
                item.setChecked(genres.get(i).equals(current));
            }
            genreMenu.getMenu().setGroupCheckable(0, true, true);
            genreMenu.setOnMenuItemClickListener(item -> {
                FilterOptions filters = mAdapter.getFilters();
                if (filters == null) filters = new FilterOptions();
                filters.setGenre(item.getItemId() == 0 ? null : genres.get(item.getItemId() - 1));
                mAdapter.setFilters(filters);
                updateGenreChip();
                retrieveItems();
                return true;
            });
            genreMenu.show();
            return null;
        }));
        mGenreButton.setContentDescription(getString(R.string.lbl_genres));
        binding.toolBar.addView(mGenreButton);

        JumplistPopup jumplistPopup = new JumplistPopup();
        mLetterButton = createChip(R.drawable.ic_jump_letter, "A–Z");
        mLetterButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                //Open letter jump popup
                jumplistPopup.show();
            }
        });
        mLetterButton.setContentDescription(getString(R.string.lbl_by_letter));
        binding.toolBar.addView(mLetterButton);
        setupLetterRail();

        if (mFolder.getDisplayPreferencesId() != null) {
            MutableStateFlow<Boolean> settingsVisible = BrowseGridFragmentHelperKt.createSettingsVisibility(BrowseGridFragment.this);
            mSettingsButton = new ImageButton(requireContext(), null, 0, R.style.Button_Icon);
            mSettingsButton.setImageResource(R.drawable.ic_settings);
            mSettingsButton.setMaxHeight(size);
            mSettingsButton.setAdjustViewBounds(true);
            mSettingsButton.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    settingsVisible.setValue(true);
                }
            });
            mSettingsButton.setContentDescription(getString(R.string.lbl_settings));
            binding.toolBar.addView(mSettingsButton);
            BrowseGridFragmentHelperKt.addSettings(BrowseGridFragment.this, binding.settings, mFolder.getId(), mFolder.getDisplayPreferencesId(), settingsVisible);
        }
    }

    /** A Tiefsee chip: icon and short text in a pill, violet when switched on. */
    private Button createChip(@DrawableRes int icon, String label) {
        Button chip = new Button(requireContext(), null, 0, R.style.Button_Chip);
        chip.setText(label);
        Drawable drawable = Objects.requireNonNull(ContextCompat.getDrawable(requireContext(), icon)).mutate();
        int iconSize = Utils.convertDpToPixel(requireContext(), 16);
        drawable.setBounds(0, 0, iconSize, iconSize);
        chip.setCompoundDrawablesRelative(drawable, null, null, null);
        chip.setCompoundDrawableTintList(ContextCompat.getColorStateList(requireContext(), R.color.chip_text));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.setMarginStart(Utils.convertDpToPixel(requireContext(), 8));
        chip.setLayoutParams(params);
        return chip;
    }

    /** The genre chip names the chosen genre and is lit while one is set. */
    private void updateGenreChip() {
        if (mGenreButton == null) return;
        String genre = mAdapter != null && mAdapter.getFilters() != null ? mAdapter.getFilters().getGenre() : null;
        mGenreButton.setText(genre != null ? genre : getString(R.string.lbl_genres));
        mGenreButton.setActivated(genre != null);
    }

    /** The sort chip names the current order, e.g. "Name" or "Date added". */
    private void updateSortChip() {
        if (mSortButton == null || mAdapter == null || mAdapter.getSortBy() == null) return;
        SortOption option = getSortOption(mAdapter.getSortBy());
        if (option != null) mSortButton.setText(option.name);
        updateLetterRail();
    }

    /** Letters right of the grid: one press jumps to the titles starting with that letter. */
    private void setupLetterRail() {
        binding.letterRail.removeAllViews();
        String letters = "#" + getString(R.string.byletter_letters);
        int letterWidth = Utils.convertDpToPixel(requireContext(), 22);
        int letterHeight = Utils.convertDpToPixel(requireContext(), 14);
        for (char letter : letters.toCharArray()) {
            TextView view = new TextView(requireContext());
            view.setText(String.valueOf(letter));
            view.setGravity(Gravity.CENTER);
            view.setTextSize(10);
            view.setIncludeFontPadding(false);
            view.setTextColor(ContextCompat.getColorStateList(requireContext(), R.color.letter_rail_text));
            view.setBackgroundResource(R.drawable.letter_rail_back);
            view.setFocusable(true);
            view.setOnClickListener(v -> {
                String start = String.valueOf(letter);
                // Same letter again shows everything
                if (start.equals(mAdapter.getStartLetter())) start = null;
                mAdapter.setStartLetter(start);
                loadGrid();
                markRailLetter();
            });
            binding.letterRail.addView(view, new LinearLayout.LayoutParams(letterWidth, letterHeight));
        }
        updateLetterRail();
        binding.letterRail.post(this::fitLetterRail);
    }

    // With a larger interface size all letters don't fit below the chips, so they get smaller instead of being cut off
    private void fitLetterRail() {
        if (binding == null || binding.letterRail.getChildCount() == 0) return;
        View parent = (View) binding.letterRail.getParent();
        int available = parent.getHeight() - binding.letterRail.getTop() - Utils.convertDpToPixel(requireContext(), 36);
        int fullHeight = Utils.convertDpToPixel(requireContext(), 14);
        int height = Math.max(Utils.convertDpToPixel(requireContext(), 8), Math.min(fullHeight, available / binding.letterRail.getChildCount()));
        if (height == fullHeight) return;
        float textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 10, getResources().getDisplayMetrics()) * height / fullHeight;
        for (int i = 0; i < binding.letterRail.getChildCount(); i++) {
            TextView letter = (TextView) binding.letterRail.getChildAt(i);
            letter.getLayoutParams().height = height;
            letter.setTextSize(TypedValue.COMPLEX_UNIT_PX, textSize);
        }
        binding.letterRail.requestLayout();
    }

    private void updateLetterRail() {
        if (binding == null || mAdapter == null) return;
        boolean show = ItemSortBy.SORT_NAME.equals(mAdapter.getSortBy()) && binding.letterRail.getChildCount() > 0;
        binding.letterRail.setVisibility(show ? View.VISIBLE : View.GONE);
        // Keep the posters clear of the letters
        ViewGroup.MarginLayoutParams gridParams = (ViewGroup.MarginLayoutParams) binding.rowsFragment.getLayoutParams();
        int end = show ? Utils.convertDpToPixel(requireContext(), LETTER_RAIL_SPACE_DP) : 0;
        if (gridParams.getMarginEnd() != end) {
            gridParams.setMarginEnd(end);
            binding.rowsFragment.setLayoutParams(gridParams);
        }
        markRailLetter();
    }

    private void markRailLetter() {
        String start = mAdapter != null ? mAdapter.getStartLetter() : null;
        for (int i = 0; i < binding.letterRail.getChildCount(); i++) {
            TextView view = (TextView) binding.letterRail.getChildAt(i);
            view.setActivated(start != null && start.contentEquals(view.getText()));
        }
    }

    class JumplistPopup {
        private final int WIDTH = Utils.convertDpToPixel(requireContext(), 900);
        private final int HEIGHT = Utils.convertDpToPixel(requireContext(), 55);

        private final PopupWindow popupWindow;
        private final AlphaPickerView alphaPicker;

        JumplistPopup() {
            PopupEmptyBinding layout = PopupEmptyBinding.inflate(getLayoutInflater(), binding.rowsFragment, false);
            popupWindow = new PopupWindow(layout.emptyPopup, WIDTH, HEIGHT, true);
            popupWindow.setOutsideTouchable(true);
            popupWindow.setAnimationStyle(R.style.WindowAnimation_SlideTop);

            alphaPicker = new AlphaPickerView(requireContext(), null);
            alphaPicker.setOnAlphaSelected(letter -> {
                mAdapter.setStartLetter(letter.toString());
                loadGrid();
                markRailLetter();
                dismiss();
                return null;
            });

            layout.emptyPopup.addView(alphaPicker);
        }

        public void show() {
            popupWindow.showAtLocation(binding.rowsFragment, Gravity.TOP, binding.rowsFragment.getLeft(), binding.rowsFragment.getTop());
            if (mAdapter.getStartLetter() != null && !mAdapter.getStartLetter().isEmpty()) {
                alphaPicker.focus(mAdapter.getStartLetter().charAt(0));
            }
        }

        public void dismiss() {
            if (popupWindow != null && popupWindow.isShowing()) {
                popupWindow.dismiss();
            }
        }
    }

    private void setupEventListeners() {
        if (mGridPresenter != null) {
            if (mGridPresenter instanceof HorizontalGridPresenter)
                ((HorizontalGridPresenter) mGridPresenter).setOnItemViewClickedListener(mClickedListener);
            else if (mGridPresenter instanceof VerticalGridPresenter)
                ((VerticalGridPresenter) mGridPresenter).setOnItemViewClickedListener(mClickedListener);
        }
        mClickedListener.registerListener(new ItemViewClickedListener());
        mSelectedListener.registerListener(new ItemViewSelectedListener());

        CoroutineUtils.readCustomMessagesOnLifecycle(getLifecycle(), customMessageRepository.getValue(), message -> {
            if (message.equals(CustomMessage.RefreshCurrentItem.INSTANCE)) refreshCurrentItem();
            return null;
        });
    }

    private void refreshCurrentItem() {
        if (mCurrentItem == null) return;
        Timber.i("Refresh item \"%s\"", mCurrentItem.getFullName(requireContext()));
        ItemRowAdapterHelperKt.refreshItem(mAdapter, api.getValue(), this, mCurrentItem, refreshed -> {
            //Now - if filtered make sure we still pass
            // Check the refreshed item: the old one still has the state from before (e.g. not yet played)
            // The screen may have been left while the item was loading
            if (refreshed == null || binding == null || mAdapter.getFilters() == null) return null;
            if ((mAdapter.getFilters().isFavoriteOnly() && !refreshed.isFavorite()) || (mAdapter.getFilters().isUnwatchedOnly() && refreshed.isPlayed())) {
                // if we are about to remove the current item, throw focus to toolbar so framework doesn't crash
                binding.toolBar.requestFocus();
                int index = mAdapter.indexOf(refreshed);
                mAdapter.remove(refreshed);
                mAdapter.setTotalItems(mAdapter.getTotalItems() - 1);
                updateCounter(index + 1);
            }
            return null;
        });
    }

    private final class ItemViewClickedListener implements OnItemViewClickedListener {
        @Override
        public void onItemClicked(final Presenter.ViewHolder itemViewHolder, Object item,
                                  RowPresenter.ViewHolder rowViewHolder, Row row) {

            if (!(item instanceof BaseRowItem)) return;
            itemLauncher.getValue().launch((BaseRowItem) item, mAdapter, requireContext());
        }
    }

    private final Runnable mDelayedSetItem = new Runnable() {
        @Override
        public void run() {
            if (!getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.STARTED)) return;

            if (HomeBackdrop.isLibraryEnabled(userPreferences.getValue(), mFolder.getId())) backgroundService.getValue().setBackground(mCurrentItem.getBaseItem());
            else backgroundService.getValue().clearBackgrounds();
            setItem(mCurrentItem);
        }
    };

    private final class ItemViewSelectedListener implements OnItemViewSelectedListener {
        @Override
        public void onItemSelected(Presenter.ViewHolder itemViewHolder, Object item,
                                   RowPresenter.ViewHolder rowViewHolder, Row row) {
            mHandler.removeCallbacks(mDelayedSetItem);
            if (!(item instanceof BaseRowItem)) {
                mCurrentItem = null;
                binding.title.setText(mainTitle);
                //fill in default background
                backgroundService.getValue().clearBackgrounds();
            } else {
                mCurrentItem = (BaseRowItem) item;
                binding.title.setText(mCurrentItem.getName(requireContext()));
                binding.infoRow.removeAllViews();
                mHandler.postDelayed(mDelayedSetItem, VIEW_SELECT_UPDATE_DELAY);

                if (!determiningPosterSize) {
                    // The grid already knows the position; indexOf would scan the whole list on every key press
                    int position = mGridView != null ? mGridView.getSelectedPosition() : -1;
                    mAdapter.loadMoreItemsIfNeeded(position >= 0 ? position : mAdapter.indexOf(mCurrentItem));
                }
            }
        }
    }
}
