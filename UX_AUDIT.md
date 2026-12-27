# UX audit

Made on 28 December 2026 with version 1.4.0, from pictures of every page on an Android 14 phone (light, dark, 160 % text, Arabic) and from the code of every sheet. The rules below come from public guidance; what each one means for Mizan is my own reading.

## What good looks like

| Topic | Rule used here | Source |
|---|---|---|
| Navigation | Three to five destinations at the bottom, each with a short label that is never cut | [Material: bottom navigation](https://m1.material.io/components/bottom-navigation.html), [Android: layout and navigation](https://developer.android.com/design/ui/mobile/guides/layout-and-content/layout-and-nav-patterns) |
| Reach | What is done most sits low on the screen. Actions in the top corner are for things done rarely. The "thumb zone" itself is debated, so nothing depends on it alone | [Touch-friendly design](https://addyosmani.com/blog/touch-friendly-design/) |
| One main action | One floating button for the most important action of a page | [Android: layout and navigation](https://developer.android.com/design/ui/mobile/guides/layout-and-content/layout-and-nav-patterns) |
| Showing less first | The essential first, the rest one tap away | [Fintech insights](https://medium.com/nerdwallet-design/five-insights-from-five-years-in-fintech-b7d45c9779a7) |
| Empty pages | Say what belongs here, teach it, and give the way to the first step | [NN/g: empty states](https://www.nngroup.com/articles/empty-state-interface-design/) |
| Own layout | Most people keep the default, so the default must be good. Customizing must be easy to find, quick, and easy to take back | [NN/g: customization](https://www.nngroup.com/articles/customization/) |
| Dragging | Never the only way: buttons for moving up and down as well | [WCAG 2.2, 2.5.7](https://www.w3.org/WAI/WCAG22/Understanding/dragging-movements.html) |
| Mistakes | Undo instead of "Are you sure?" for everything that can be taken back | [Android: confirming and acknowledging](https://stuff.mit.edu/afs/sipb/project/android/docs/design/patterns/confirming-acknowledging.html) |
| Touch and contrast | 48 × 48 dp for everything that can be tapped; 4.5 : 1 for text, 3 : 1 for large text and signs | [Android: accessibility](https://developer.android.com/guide/topics/ui/accessibility/apps) |
| Right to left | Layout and arrows are mirrored; figures, clocks and check marks are not | [Material: bidirectionality](https://m2.material.io/design/usability/bidirectionality.html) |

## Findings

Priority: **1** confuses or loses work, **2** costs a tap or a second every time, **3** looks unfinished.

| # | Where | Finding | Priority | Plan |
|---|---|---|---|---|
| 1 | Transactions | Putting money in savings appears as two rows called "Transfer", "Transfer in" and "Transfer out" | 1 | One row: "Put in savings", Cash → Savings |
| 2 | Bottom bar | 30 features are behind a small icon on Home or a row in Settings | 1 | Tools is the fifth tab, with search on top; the row in Settings goes |
| 3 | Add form | Swiping the form away loses what was typed, without a word | 1 | A message with Undo brings the form back as it was |
| 4 | Every form | Save is grey and nothing says why | 1 | The button of the add form says what is missing |
| 5 | Add form, 160 % text | "Expe…", "Inco…", "Savi…", "Tran…" | 1 | Labels in narrow columns stop growing before they are cut |
| 6 | Home | One fixed idea of what matters. Arranging is hidden at the end, and new cards cannot be found | 2 | Edit Home: add, remove, drag or move with buttons, compact or full, back to the default; a catalog of every widget |
| 7 | Home | Sixteen cards by default are too many for a new person | 2 | A calm default; everything else is in the catalog |
| 8 | Goals, bills, debts, accounts and nine more lists | "Add" is a small + in the top corner, the furthest point for a thumb, and appears twice when the list is empty | 2 | A labeled button at the bottom edge, always in the same place |
| 9 | Half of the pages | No question mark | 2 | Every page explains itself |
| 10 | Home bar | Four signs next to the title, two of which are also on the card below | 3 | Help, hide amounts, edit. The assistant stays on the card, settings move to Tools |
| 11 | Automatic rules, receipts | An empty page without a next step | 2 | What it is for, and a button that starts it |
| 12 | Bills, debts, templates, wait list | The same gray box as a picture for four different things | 3 | A sign of its own for each |
| 13 | Savings, export, outlook | Chips stick to the title above them | 3 | The same distance everywhere |
| 14 | Settings | The account appears twice | 3 | Once, at the top |
| 15 | Whole app | Saving, switching and dropping feel the same as nothing | 3 | A short tap to feel for saving, a softer one for moving |
| 16 | Start of the app | A lonely spinner until the figures are read | 3 | The outline of the cards, so the page does not jump |
| 17 | Colors | Contrast was only judged by eye | 2 | Every text color is computed against its background in all themes, as a test |

## After the changes

All 17 findings are done in version 1.5.0. The way there from Home, in taps:

| Task | 1.4.0 | 1.5.0 |
|---|---|---|
| Add an expense | 1 + amount + save | the same, and one tap in all with the speed dial |
| Add a salary, move money to savings | 1 + amount + save | the same |
| Open any tool | 2 after scrolling Home, or 3 through Settings | 2: Tools and the tool; or search |
| Tick something off the shopping list | 4 | 1 with the widget |
| Change Home | scroll to the end of Home, then a sheet | 1, from the top of Home |
| Get a closed form back | not possible | 1 |

### Second look

Made on pictures of the finished pages: light, dark, OLED black, 160 % text and Arabic.

| # | Where | Finding | Done |
|---|---|---|---|
| 18 | Debts widget | A full green bar next to a debt that nobody paid off yet | The bar shows what is paid since the highest amount |
| 19 | Savings widget | "In 1 year" equal to today when nothing was saved in earlier months | A sentence instead, until there is a month to go by |
| 20 | Tip widget | The tip was cut after two lines | It is shown in full |
| 21 | Empty widgets | The button stood 12 dp to the right of the text above it | One edge |
| 22 | Add form, 160 % text | "Type" was all that was left of "Type an amount" | "Save and add more" makes room |
| 23 | Dollar price, 160 % text | One word per line | The price moves below |
| 24 | Arabic | "5%+" and "2÷" | The signs keep their place |
| 25 | Budgets and Divide money | Two different figures for the same plan | One way of counting |
| 26 | Dark themes | Button text at 2.3 : 1 with five accents | At least 4.5 : 1, computed in a test |

Left as it is: the + button covers the end of a line while a list is not scrolled to its end. The list can be scrolled past the button, and a button that hides while scrolling would have to be waited for.
