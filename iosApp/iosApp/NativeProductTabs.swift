import SwiftUI
import YeonsikShared

/// The tab controller owns the bar even when a nested workout screen hosts UIKit or Compose.
struct NativeProductTabs<Page: View>: UIViewControllerRepresentable {
    let selected: ProductTab
    let barHidden: Bool
    let icon: (ProductTab) -> String
    let select: (ProductTab) -> Void
    let page: (ProductTab) -> Page

    func makeCoordinator() -> Coordinator { Coordinator(select: select) }

    func makeUIViewController(context: Context) -> UITabBarController {
        let controller = UITabBarController()
        // The linked iOS 26+ SDK supplies the floating Liquid Glass tab bar.
        // Keep all four destinations visible when the user scrolls.
        if #available(iOS 26.0, *) { controller.tabBarMinimizeBehavior = .never }
        controller.tabBar.tintColor = UIColor(Color.fitnessAction)
        controller.viewControllers = ProductTab.companion.ordered.enumerated().map { index, tab in
            let host = UIHostingController(rootView: page(tab))
            host.tabBarItem = UITabBarItem(title: tab.label, image: UIImage(systemName: icon(tab)), tag: index)
            return host
        }
        controller.delegate = context.coordinator
        context.coordinator.swipes.install(on: controller)
        return controller
    }

    func updateUIViewController(_ controller: UITabBarController, context: Context) {
        context.coordinator.select = select
        context.coordinator.swipes.select = select
        let tabs = ProductTab.companion.ordered
        for (tab, child) in zip(tabs, controller.viewControllers ?? []) {
            (child as? UIHostingController<Page>)?.rootView = page(tab)
        }
        if let index = tabs.firstIndex(of: selected), controller.selectedIndex != index {
            controller.selectedIndex = index
        }
        if #available(iOS 18, *) {
            if controller.isTabBarHidden != barHidden { controller.setTabBarHidden(barHidden, animated: false) }
        } else if controller.tabBar.isHidden != barHidden {
            controller.tabBar.isHidden = barHidden
            controller.view.setNeedsLayout()
        }
    }

    final class Coordinator: NSObject, UITabBarControllerDelegate {
        let swipes = RootTabSwipes()
        var select: (ProductTab) -> Void
        init(select: @escaping (ProductTab) -> Void) { self.select = select }

        func tabBarController(_ tabBarController: UITabBarController, didSelect viewController: UIViewController) {
            guard let index = tabBarController.viewControllers?.firstIndex(of: viewController) else { return }
            select(ProductTab.companion.ordered[index])
        }
    }
}

/// UIKit owns gesture arbitration. ProductTab owns ordering and the no-wrap rule.
final class RootTabSwipes: NSObject, UIGestureRecognizerDelegate {
    weak var tabs: UITabBarController?
    var select: ((ProductTab) -> Void)?

    func install(on tabs: UITabBarController) {
        self.tabs = tabs
        for direction: UISwipeGestureRecognizer.Direction in [.left, .right] {
            let swipe = UISwipeGestureRecognizer(target: self, action: #selector(swipeTab(_:)))
            swipe.direction = direction
            swipe.cancelsTouchesInView = false
            swipe.delegate = self
            tabs.view.addGestureRecognizer(swipe)
        }
    }

    private func atRoot(_ page: UIViewController) -> Bool {
        if page.presentedViewController != nil || page.transitionCoordinator != nil { return false }
        if let stack = page as? UINavigationController, stack.viewControllers.count > 1 { return false }
        return page.children.allSatisfy { atRoot($0) }
    }

    func gestureRecognizer(_ gestureRecognizer: UIGestureRecognizer, shouldReceive touch: UITouch) -> Bool {
        guard !UIAccessibility.isVoiceOverRunning, let tabs, tabs.presentedViewController == nil,
              let page = tabs.selectedViewController, atRoot(page) else { return false }
        var ancestor = touch.view
        while let view = ancestor {
            // Do not steal a row's delete gesture, a control drag or a nested horizontal scroll.
            if view is UIControl || view is UITabBar || view is UINavigationBar { return false }
            if let cell = view as? UICollectionViewCell,
               let list = cell.superview as? UICollectionView, let index = list.indexPath(for: cell),
               index.section != 0 || index.item != 0 { return false }
            if let scroll = view as? UIScrollView,
               scroll.isDragging || scroll.contentSize.width > scroll.bounds.width + 1 { return false }
            ancestor = view.superview
        }
        return true
    }

    func gestureRecognizer(_ gestureRecognizer: UIGestureRecognizer,
                           shouldRecognizeSimultaneouslyWith other: UIGestureRecognizer) -> Bool {
        other is UIPanGestureRecognizer
    }

    @objc private func swipeTab(_ swipe: UISwipeGestureRecognizer) {
        guard swipe.state == .ended, let tabs, tabs.presentedViewController == nil,
              let page = tabs.selectedViewController, atRoot(page) else { return }
        let order = ProductTab.companion.ordered
        guard order.indices.contains(tabs.selectedIndex) else { return }
        let rtl = tabs.view.effectiveUserInterfaceLayoutDirection == .rightToLeft
        if let next = order[tabs.selectedIndex].adjacent(forward: (swipe.direction == .left) != rtl) {
            select?(next)
        }
    }
}
