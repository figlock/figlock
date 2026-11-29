import Shared
import SwiftUI

/// One remote in the list: name, state, and a colored badge so the problem rows stand out.
struct RemoteRow: View {
    let row: SyncModel.Row
    /// The signed-in account (Google Drive), so the person can tell which one holds the copy.
    var account: String?

    var body: some View {
        HStack(spacing: FLSpace.s3) {
            FLIconTile(symbol: row.entry.symbol)
            VStack(alignment: .leading, spacing: 2) {
                Text(row.entry.storageTitle).font(FLFont.ui(FLRowText.title)).foregroundStyle(FLColor.text)
                // Drive shows the account, a folder its name: the same line in the same style.
                if let line = account ?? (row.entry.kind == .folder ? row.entry.name : nil) {
                    Text(line).font(FLFont.ui(FLRowText.subtitle, relativeTo: .subheadline))
                        .foregroundStyle(FLColor.textSecondary).lineLimit(1).truncationMode(.middle)
                        .accessibilityIdentifier(row.entry.kind == .drive ? "drive-account-email" : "folder-name")
                }
                HStack(spacing: FLSpace.s1) {
                    Image(systemName: row.state.symbol).font(.system(size: 12))
                    Text(row.state.title)
                }
                .font(FLFont.ui(FLRowText.subtitle, relativeTo: .subheadline)).foregroundStyle(row.state.tone.color)
            }
            Spacer(minLength: 0)
        }
        .padding(.vertical, FLRow.verticalPadding)
        .frame(minHeight: FLSize.controlHeightLg)
        .accessibilityElement(children: .combine)
    }
}
