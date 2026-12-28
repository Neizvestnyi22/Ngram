package org.telegram.ui.iv;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.recyclerview.widget.DefaultItemAnimator;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.RichMessageLayout;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_aicompose;
import org.telegram.tgnet.tl.TL_iv;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Cells.EditTextCell;
import org.telegram.ui.Components.BottomSheetWithRecyclerListView;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.ScaleStateListAnimator;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Stories.recorder.ButtonWithCounterView;

import java.util.ArrayList;

public class RichAIComposeSheet extends BottomSheetWithRecyclerListView {

    private final int currentAccount;
    private final Utilities.Callback<TL_iv.RichMessage> onAddToPage;

    private UniversalAdapter adapter;

    private final FrameLayout topView;
    private final FrameLayout previewBox;
    private final RichMessageLayout.PreviewView previewView;

    private final FrameLayout promptBox;
    private final EditTextCell promptCell;
    private final ButtonWithCounterView button;
    /** Ngram: which AI writes, Telegram's or the user's own. */
    private final FrameLayout aiBox;
    private final org.telegram.ui.Cells.TextCell aiCell;
    private final org.telegram.ui.Cells.TextCell webCell;
    private final org.telegram.ui.Cells.TextCell roleCell;
    private Runnable stopOwn;

    private boolean loading;
    private int reqId;
    private TL_iv.RichMessage result;

    public RichAIComposeSheet(Context context, int currentAccount, Theme.ResourcesProvider resourcesProvider, Utilities.Callback<TL_iv.RichMessage> onAddToPage) {
        super(context, null, true, false, false, resourcesProvider);
        this.currentAccount = currentAccount;
        this.onAddToPage = onAddToPage;

        setBackgroundColorKey(Theme.key_windowBackgroundGray);
        fixNavigationBarKey(Theme.key_windowBackgroundGray);

        topView = new FrameLayout(context);

        final TextView titleView = new TextView(context);
        titleView.setText(getString(R.string.ArticleAICreate));
        titleView.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 20);
        titleView.setTypeface(AndroidUtilities.bold());
        ThemeBind.textColor(titleView, Theme.key_windowBackgroundWhiteBlackText, resourcesProvider);
        titleView.setGravity(Gravity.LEFT | Gravity.CENTER_VERTICAL);
        topView.addView(titleView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 56, Gravity.LEFT | Gravity.TOP, 22, 6, 56, 0));

        headerPaddingTop = dp(-8);

        final ImageView closeButton = new ImageView(context);
        closeButton.setImageResource(R.drawable.ic_close_white);
        closeButton.setScaleType(ImageView.ScaleType.CENTER);
        ThemeBind.colorFilter(closeButton, Theme.key_windowBackgroundWhiteBlackText, resourcesProvider, PorterDuff.Mode.SRC_IN);
        ScaleStateListAnimator.apply(closeButton);
        closeButton.setOnClickListener(v -> dismiss());
        topView.addView(closeButton, LayoutHelper.createFrame(48, 48, Gravity.RIGHT | Gravity.TOP, 0, 10, 12, 0));

        previewBox = new FrameLayout(context);
        previewView = new RichMessageLayout.PreviewView(context, currentAccount, resourcesProvider);
        previewView.setPadding(dp(14), dp(12), dp(14), dp(12));
        ThemeBind.fillBackground(previewView, Theme.createRoundRectDrawable(dp(12), Theme.getColor(Theme.key_windowBackgroundWhite, resourcesProvider)), ThemeBind.of(Theme.key_windowBackgroundWhite), resourcesProvider);
        previewBox.addView(previewView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        previewBox.setPadding(dp(12), dp(12), dp(12), 0);

        promptBox = new FrameLayout(context);
        promptCell = new EditTextCell(context, getString(R.string.ArticleAIPrompt), true, false, MessagesController.getInstance(currentAccount).config.aicomposeTonePromptLengthMax.get(), resourcesProvider);
        promptCell.editText.setImeOptions(EditorInfo.IME_ACTION_DONE);
        promptCell.editText.setMaxLines(5);
        ThemeBind.fillBackground(promptCell, Theme.createRoundRectDrawable(dp(20), Theme.getColor(Theme.key_windowBackgroundWhite, resourcesProvider)), ThemeBind.of(Theme.key_windowBackgroundWhite), resourcesProvider);
        promptCell.editText.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                if (result != null) {
                    resetResult();
                }
                updateButtonEnabled();
            }
        });
        promptBox.addView(promptCell, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        promptBox.setPadding(dp(12), 0, dp(12), 0);

        aiBox = new FrameLayout(context);
        aiCell = new org.telegram.ui.Cells.TextCell(context, resourcesProvider);
        aiCell.setBackground(Theme.createRadSelectorDrawable(Theme.getColor(Theme.key_windowBackgroundWhite, resourcesProvider), Theme.getColor(Theme.key_listSelector, resourcesProvider), 20, 20));
        aiCell.setOnClickListener(v -> {
            if (loading) return;
            AndroidUtilities.hideKeyboard(promptCell.editText);
            org.ngram.extra.ArticleAi.choose(context, resourcesProvider, currentAccount, this::updateAi);
        });
        aiBox.addView(aiCell, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 50));
        webCell = new org.telegram.ui.Cells.TextCell(context, resourcesProvider);
        webCell.setBackground(Theme.createRadSelectorDrawable(Theme.getColor(Theme.key_windowBackgroundWhite, resourcesProvider), Theme.getColor(Theme.key_listSelector, resourcesProvider), 16, 16));
        webCell.setOnClickListener(v -> {
            if (loading) return;
            AndroidUtilities.hideKeyboard(promptCell.editText);
            org.ngram.extra.AiWebMenu.show(context, resourcesProvider, org.ngram.extra.ArticleAi.own(currentAccount), this::updateAi);
        });
        aiBox.addView(webCell, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 50, Gravity.TOP, 0, 58, 0, 0));
        roleCell = new org.telegram.ui.Cells.TextCell(context, resourcesProvider);
        roleCell.setBackground(Theme.createRadSelectorDrawable(Theme.getColor(Theme.key_windowBackgroundWhite, resourcesProvider), Theme.getColor(Theme.key_listSelector, resourcesProvider), 16, 16));
        roleCell.setOnClickListener(v -> {
            if (loading) return;
            AndroidUtilities.hideKeyboard(promptCell.editText);
            org.ngram.extra.ArticlePrompt.edit(context, resourcesProvider, this::updateAi);
        });
        aiBox.addView(roleCell, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 50, Gravity.TOP, 0, 116, 0, 0));
        aiBox.setPadding(dp(12), dp(12), dp(12), 0);
        updateAi();

        button = new ButtonWithCounterView(context, resourcesProvider).setRound();
        button.setText(getString(R.string.ArticleAIGenerate), false);
        button.setOnClickListener(v -> onButtonClick());
        containerView.addView(button, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 48, Gravity.BOTTOM | Gravity.FILL_HORIZONTAL, 12, 12, 12, 12));
        ((ViewGroup.MarginLayoutParams) button.getLayoutParams()).leftMargin += backgroundPaddingLeft;
        ((ViewGroup.MarginLayoutParams) button.getLayoutParams()).rightMargin += backgroundPaddingLeft;

        final DefaultItemAnimator itemAnimator = new DefaultItemAnimator();
        itemAnimator.setSupportsChangeAnimations(false);
        itemAnimator.setDelayAnimations(false);
        itemAnimator.setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT);
        itemAnimator.setDurations(350);
        recyclerListView.setItemAnimator(itemAnimator);
        recyclerListView.setPadding(backgroundPaddingLeft, 0, backgroundPaddingLeft, dp(12 + 48 + 12));
        recyclerListView.setClipToPadding(false);

        adapter.update(false);

        updateButtonEnabled();
    }

    @Override
    public void show() {
        super.show();
        AndroidUtilities.runOnUIThread(() -> {
            AndroidUtilities.showKeyboard(promptCell.editText);
        }, 200);
    }

    @Override
    protected CharSequence getTitle() {
        return getString(R.string.ArticleAICreate);
    }

    @Override
    protected RecyclerListView.SelectionAdapter createAdapter(RecyclerListView listView) {
        return adapter = new UniversalAdapter(listView, getContext(), currentAccount, 0, true, this::fillItems, resourcesProvider);
    }

    private void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        items.add(UItem.asCustom(1, topView));
        items.add(UItem.asCustom(3, promptBox));
        if (org.ngram.extra.ArticleAi.on()) items.add(UItem.asCustom(4, aiBox));
        if (result != null) {
            items.add(UItem.asCustom(2, previewBox));
        }
    }

    private void updateAi() {
        aiCell.setTextAndValueAndIcon(getString(R.string.FtArticleAi), org.ngram.extra.ArticleAi.name(currentAccount), R.drawable.msg_bots, false);
        webCell.setTextAndValueAndIcon(getString(R.string.NgramAiWeb), org.ngram.extra.AiWebMenu.name(), R.drawable.msg_language, false);
        roleCell.setTextAndValueAndIcon(getString(R.string.NgramPrompt), org.ngram.extra.ArticlePrompt.name(), R.drawable.msg_edit, false);
        // Telegram's own AI cannot be told anything of this
        // the user's own service takes a wish of any length
        promptCell.setMaxLength(org.ngram.extra.ArticleAi.own(currentAccount) ? -1 : MessagesController.getInstance(currentAccount).config.aicomposeTonePromptLengthMax.get());
        roleCell.setVisibility(org.ngram.extra.ArticleAi.own(currentAccount) ? android.view.View.VISIBLE : android.view.View.GONE);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        // a service may have been added in the settings that were open above
        if (hasFocus) updateAi();
    }

    private void updateButtonEnabled() {
        if (result != null) {
            button.setEnabled(true);
            return;
        }
        button.setEnabled(!TextUtils.isEmpty(promptCell.editText.getText().toString().trim()));
    }

    private void onButtonClick() {
        if (loading) return;
        if (result != null) {
            if (onAddToPage != null) onAddToPage.run(result);
            dismiss();
            return;
        }
        final String prompt = promptCell.editText.getText().toString().trim();
        if (TextUtils.isEmpty(prompt)) return;
        if (!promptCell.validate()) {
            AndroidUtilities.shakeViewSpring(promptCell, 4);
            return;
        }
        loading = true;
        button.setLoading(true);

        if (org.ngram.extra.ArticleAi.own(currentAccount)) {
            AndroidUtilities.hideKeyboard(promptCell.editText);
            stopOwn = org.ngram.extra.ArticleAi.write(getContext(), resourcesProvider, currentAccount, prompt, article -> {
                loading = false;
                stopOwn = null;
                button.setLoading(false);
                showResult(article);
                org.ngram.extra.AiWebMenu.told(container, resourcesProvider);
            }, (code, message) -> {
                loading = false;
                stopOwn = null;
                button.setLoading(false);
                AndroidUtilities.shakeViewSpring(button, 4);
                if (code != 0) com.exteragram.messenger.ai.AiController.showErrorBulletin(container, resourcesProvider, code, message, null);
            });
            return;
        }

        final TLRPC.TL_messages_composeRichMessageWithAI req = new TLRPC.TL_messages_composeRichMessageWithAI();
        final TL_aicompose.inputAiComposeToneSingleUse tone = new TL_aicompose.inputAiComposeToneSingleUse();
        tone.custom_prompt = prompt;
        req.tone = tone;
        reqId = ConnectionsManager.getInstance(currentAccount).sendRequest(req, (res, err) -> AndroidUtilities.runOnUIThread(() -> {
            loading = false;
            reqId = 0;
            button.setLoading(false);
            if (res instanceof TLRPC.TL_composedRichMessageWithAI) {
                showResult(((TLRPC.TL_composedRichMessageWithAI) res).result);
            } else {
                AndroidUtilities.shakeViewSpring(button, 4);
            }
        }));

        AndroidUtilities.hideKeyboard(promptCell.editText);
    }

    private void showResult(TL_iv.RichMessage richMessage) {
        if (richMessage == null) {
            AndroidUtilities.shakeViewSpring(button, 4);
            return;
        }
        result = richMessage;
        previewView.set(richMessage);
        button.setText(getString(R.string.ArticleAIAddToPage), true);
        updateButtonEnabled();
        if (adapter != null) adapter.update(true);
    }

    private void resetResult() {
        if (result == null) return;
        result = null;
        button.setText(getString(R.string.ArticleAIGenerate), true);
        if (adapter != null) adapter.update(true);
    }

    @Override
    public void dismiss() {
        if (stopOwn != null) {
            stopOwn.run();
            stopOwn = null;
        }
        if (reqId != 0) {
            ConnectionsManager.getInstance(currentAccount).cancelRequest(reqId, true);
            reqId = 0;
        }
        AndroidUtilities.hideKeyboard(promptCell.editText);
        super.dismiss();
    }
}
